using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Microsoft.ML.OnnxRuntime;
using Windows.Graphics.Imaging;
using Windows.Media.FaceAnalysis;
using Windows.Media.Ocr;
using Windows.Storage.Streams;

namespace TagSprig;

/// <summary>Offline Chinese-CLIP and OS-provided OCR. Invoke encoders on worker threads.</summary>
internal sealed class Recognition : IDisposable
{
    private const int Edge = 224;
    private static readonly float[] Mean = [0.48145466f, 0.4578275f, 0.40821073f];
    private static readonly float[] Std = [0.26862954f, 0.26130258f, 0.27577711f];
    private static readonly string Model = Path.Combine(AppContext.BaseDirectory, "Models", "clip.onnx");
    private static readonly string Vocab = Path.Combine(AppContext.BaseDirectory, "Models", "clip-vocab.txt");
    private readonly Dictionary<string, long> vocabulary = new(StringComparer.Ordinal);
    private readonly ReaderWriterLockSlim modelLifetime = new();
    private readonly Lazy<InferenceSession> session;
    private volatile bool modelAvailable = File.Exists(Model) && File.Exists(Vocab);
    private readonly Lazy<OcrEngine?> ocr = new(CreateOcr);
    private readonly Lazy<Task<FaceDetector?>> faceDetector = new(CreateFaceDetectorAsync);
    private readonly SemaphoreSlim ocrLock = new(1);
    private readonly SemaphoreSlim faceLock = new(1);
    private volatile bool disposed;

    public Recognition()
    {
        session = new Lazy<InferenceSession>(OpenModel);
    }

    public bool HasModel => !disposed && modelAvailable;
    public bool HasOcr => !disposed && ocr.Value != null;

    private static OcrEngine? CreateOcr()
    {
        try
        {
            var languages = OcrEngine.AvailableRecognizerLanguages;
            var chinese = languages.FirstOrDefault(l => l.LanguageTag.StartsWith("zh", StringComparison.OrdinalIgnoreCase));
            if (chinese != null) return OcrEngine.TryCreateFromLanguage(chinese);
            return OcrEngine.TryCreateFromUserProfileLanguages()
                ?? (languages.Count == 0 ? null : OcrEngine.TryCreateFromLanguage(languages[0]));
        }
        catch (Exception) { return null; } // No recognizer or unsupported Windows edition.
    }

    private static SoftwareBitmap GrayBitmap(BitmapSource source)
    {
        var pixels = new FormatConvertedBitmap(source, PixelFormats.Gray8, null, 0);
        var data = new byte[checked(pixels.PixelWidth * pixels.PixelHeight)];
        pixels.CopyPixels(data, pixels.PixelWidth, 0);
        using var writer = new DataWriter();
        writer.WriteBytes(data);
        return SoftwareBitmap.CreateCopyFromBuffer(writer.DetachBuffer(),
            BitmapPixelFormat.Gray8, pixels.PixelWidth, pixels.PixelHeight);
    }

    private static async Task<FaceDetector?> CreateFaceDetectorAsync()
    {
        if (!FaceDetector.IsSupported || !FaceDetector.IsBitmapPixelFormatSupported(BitmapPixelFormat.Gray8))
            return null;
        return await FaceDetector.CreateAsync();
    }

    public async Task<bool> HasFaceAsync(BitmapSource thumbnail)
    {
        if (disposed) return false;
        await faceLock.WaitAsync().ConfigureAwait(false);
        try
        {
            var detector = await faceDetector.Value.ConfigureAwait(false);
            if (disposed || detector == null) return false;
            using var bitmap = GrayBitmap(thumbnail);
            var faces = await detector.DetectFacesAsync(bitmap);
            return faces.Count > 0;
        }
        catch (Exception) { return false; }
        finally { faceLock.Release(); }
    }

    public async Task<string> ReadTextAsync(string path)
    {
        if (!HasOcr) return "";
        await ocrLock.WaitAsync().ConfigureAwait(false);
        try
        {
            if (disposed) return "";
            var source = PhotoLibrary.LoadPreview(path, Math.Min(1600, (int)OcrEngine.MaxImageDimension));
            using var bitmap = GrayBitmap(source);
            var result = await ocr.Value!.RecognizeAsync(bitmap);
            // Windows may insert spaces between individual Chinese characters.
            return Regex.Replace(result.Text, @"(?<=[\u3400-\u9FFF])\s+(?=[\u3400-\u9FFF])", "");
        }
        catch (Exception) { return ""; } // A corrupt or removed photo must not abort indexing.
        finally { ocrLock.Release(); }
    }

    public float[]? EncodeText(string text)
    {
        if (!HasModel || string.IsNullOrWhiteSpace(text)) return null;
        return Infer(text, new float[3 * Edge * Edge]);
    }

    public float[]? EncodeImage(BitmapSource thumbnail)
    {
        if (!HasModel) return null;
        const int plane = Edge * Edge;
        var pixels = new byte[plane * 3];
        try
        {
            var scaled = new TransformedBitmap(thumbnail, new ScaleTransform(
                (double)Edge / thumbnail.PixelWidth, (double)Edge / thumbnail.PixelHeight));
            var rgb = new FormatConvertedBitmap(scaled, PixelFormats.Rgb24, null, 0);
            rgb.CopyPixels(pixels, Edge * 3, 0);
        }
        catch (Exception ex) when (ex is COMException or IOException or ArgumentException
            or NotSupportedException or InvalidOperationException or FormatException)
        {
            return null; // Skip this codec failure without disabling inference for other files.
        }
        var input = new float[plane * 3];
        for (int channel = 0; channel < 3; channel++)
        {
            for (int i = 0; i < plane; i++)
                input[channel * plane + i] = (pixels[3 * i + channel] / 255f - Mean[channel]) / Std[channel];
        }
        return Infer(null, input);
    }

    private InferenceSession OpenModel()
    {
        long index = 0;
        // ReadLines preserves Unicode separators that are vocabulary entries.
        foreach (var word in File.ReadLines(Vocab)) vocabulary[word] = index++;
        using var options = new SessionOptions
        {
            IntraOpNumThreads = 2, InterOpNumThreads = 1, EnableCpuMemArena = false
        };
        return new InferenceSession(Model, options);
    }

    // Search and indexing can run concurrently. Disposal waits for all in-flight encoders.
    private float[]? Infer(string? phrase, float[] pixels)
    {
        modelLifetime.EnterReadLock();
        try
        {
            if (!HasModel) return null;
            var model = session.Value;
            long[] ids = phrase == null ? [101, 102] : Tokens(phrase);
            long[] mask = new long[ids.Length];
            Array.Fill(mask, 1L);
            using var tokens = OrtValue.CreateTensorValueFromMemory(ids, [1, ids.Length]);
            using var attention = OrtValue.CreateTensorValueFromMemory(mask, [1, ids.Length]);
            using var image = OrtValue.CreateTensorValueFromMemory(pixels, [1, 3, Edge, Edge]);
            using var run = new RunOptions();
            using var result = model.Run(run, ["input_ids", "attention_mask", "pixel_values"],
                [tokens, attention, image], [phrase == null ? "image_embeds" : "text_embeds"]);
            var vector = result.First().GetTensorDataAsSpan<float>().ToArray();
            float length = MathF.Sqrt(Similarity(vector, vector));
            if (!(length > 0) || !float.IsFinite(length)) return null;
            for (int i = 0; i < vector.Length; i++) vector[i] /= length;
            return vector;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or OnnxRuntimeException
            or DllNotFoundException or TypeInitializationException or BadImageFormatException)
        {
            modelAvailable = false;
            return null;
        }
        finally { modelLifetime.ExitReadLock(); }
    }

    // Match the Android encoder's WordPiece tokenization and 64-token input limit.
    private static readonly Regex Words = new(
        @"[\u3400-\u9FFF\uF900-\uFAFF]|[\p{L}-[\u3400-\u9FFF\uF900-\uFAFF]][\p{L}\p{N}-[\u3400-\u9FFF\uF900-\uFAFF]]*|\p{N}+|[^\s\p{C}]");

    private long[] Tokens(string phrase)
    {
        foreach (var (name, description) in Genres)
            phrase = phrase.Replace(name, description, StringComparison.Ordinal);
        var basic = Regex.Replace(phrase.ToLowerInvariant().Normalize(NormalizationForm.FormD), @"\p{M}+", "");
        List<long> ids = [101];
        foreach (Match match in Words.Matches(basic))
        {
            if (ids.Count >= 63) break;
            var word = match.Value;
            int before = ids.Count;
            for (int start = 0; start < word.Length && ids.Count < 63;)
            {
                // Bound longest-match work even for pasted, unbroken strings.
                int end = Math.Min(start + 100, word.Length);
                long id = 0;
                while (end > start && !vocabulary.TryGetValue((start == 0 ? "" : "##") + word[start..end], out id))
                    end--;
                if (end == start)
                {
                    ids.RemoveRange(before, ids.Count - before);
                    ids.Add(100);
                    break;
                }
                ids.Add(id);
                start = end;
            }
        }
        ids.Add(102);
        return ids.ToArray();
    }

    // Keep genre prompts aligned with PhotographyTerms.java.
    private static readonly (string, string)[] Genres =
    [
        ("纪实摄影", "真实生活事件的现场抓拍"), ("风景摄影", "自然风景，山川湖泊森林"),
        ("色彩摄影", "鲜艳饱和的色彩对比摄影"), ("女性摄影", "女性主题的人物与生活摄影"),
        ("蒙太奇摄影", "多张画面拼贴叠加的蒙太奇作品"), ("抽象摄影", "抽象的几何形状线条与纹理"),
        ("战地摄影", "战地现场纪实照片"), ("街头摄影", "城市街头的行人，街道与生活瞬间"),
        ("实验摄影", "实验性的摄影，重曝、叠影或光绘"), ("儿童摄影", "儿童游戏和童年生活的照片"),
        ("动物摄影", "动物和野生动物的照片"), ("建筑摄影", "建筑物、楼房、古建筑、塔或桥梁"),
        ("商业摄影", "产品广告静物或品牌商品展示"), ("体育摄影", "运动员在比赛场上的运动照片"),
        ("科技摄影", "科技影像，芯片、仪器或红外成像"), ("人文摄影", "人们日常生活、文化传统的纪实照片"),
        ("音乐摄影", "音乐家、乐器与舞台演出的照片"), ("环境摄影", "自然环境、地形与天气的摄影"),
        ("童话故事摄影", "梦幻童话场景的摄影"), ("海报摄影", "广告海报、平面设计和视觉排版"),
        ("微距摄影", "小物体的微距细节特写"), ("黛安-阿博特风格", "人物与日常生活环境的纪实肖像"),
        ("萝莉", "可爱风服饰，蝴蝶结、蕾丝或蓬裙的造型"), ("御姐", "成熟干练气质的时尚穿搭写真"),
        ("学生", "校园学生风格的服饰与场景"), ("甜美系", "清新甜美的生活人像写真")
    ];

    public static float Similarity(float[] a, float[] b)
    {
        if (a.Length != b.Length) return 0;
        return System.Numerics.Tensors.TensorPrimitives.Dot<float>(a, b);
    }

    public void Dispose()
    {
        modelLifetime.EnterWriteLock();
        try
        {
            if (disposed) return;
            disposed = true;
            if (session.IsValueCreated) session.Value.Dispose();
        }
        finally { modelLifetime.ExitWriteLock(); }
    }
}
