using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Windows.AI.MachineLearning;
using Windows.Globalization;
using Windows.Graphics.Imaging;
using Windows.Media.FaceAnalysis;
using Windows.Media.Ocr;
using Windows.Storage.Streams;

namespace TagSprig;

internal enum Subject { Any, Portrait, Landscape, Food, Animal }

// One set of engines per explicit filter run. Never write words or face data to disk.
internal sealed class PhotoVision : IDisposable
{
    private LearningModel? model;
    private LearningModelSession? session;
    private FaceDetector? detector;
    private OcrEngine? reader;

    internal async Task Prepare(Subject subject, string keyword)
    {
        if (subject == Subject.Portrait && detector == null)
        {
            if (!FaceDetector.IsSupported) throw new NotSupportedException("此电脑不支持 Windows 人脸检测。");
            detector = await FaceDetector.CreateAsync();
        }
        if (session == null && subject is Subject.Food or Subject.Landscape or Subject.Animal)
        {
            model = LearningModel.LoadFromFilePath(Path.Combine(AppContext.BaseDirectory, "Models", "mobilenetv2-7.onnx"));
            session = new LearningModelSession(model, new LearningModelDevice(LearningModelDeviceKind.Cpu));
        }
        if (keyword.Length > 0)
        {
            bool chinese = keyword.Any(c => c >= 0x3400 && c <= 0x9fff);
            reader = OcrEngine.TryCreateFromLanguage(new Language(chinese ? "zh-Hans-CN" : "en-US"));
            if (!chinese) reader ??= OcrEngine.TryCreateFromUserProfileLanguages();
            if (reader == null) throw new NotSupportedException(chinese
                ? "请在 Windows 语言设置中安装简体中文的光学字符识别组件。"
                : "请在 Windows 语言设置中安装文字识别组件。");
        }
    }

    private static byte[] Pixels(BitmapSource source)
    {
        var rgb = new FormatConvertedBitmap(source, PixelFormats.Bgra32, null, 0);
        int stride = rgb.PixelWidth * 4;
        var data = new byte[stride * rgb.PixelHeight];
        rgb.CopyPixels(data, stride, 0);
        return data;
    }

    private static SoftwareBitmap Bitmap(BitmapSource source)
    {
        using var writer = new DataWriter();
        writer.WriteBytes(Pixels(source));
        return SoftwareBitmap.CreateCopyFromBuffer(writer.DetachBuffer(), BitmapPixelFormat.Bgra8,
            source.PixelWidth, source.PixelHeight, BitmapAlphaMode.Ignore);
    }

    internal static string Normalize(string word) =>
        new string(word.Where(c => !char.IsWhiteSpace(c)).ToArray()).ToUpperInvariant();

    internal async Task<bool> Matches(BitmapSource source, Subject subject, string keyword)
    {
        if (subject == Subject.Portrait)
        {
            if (!await HasFace(source)) return false;
        }
        else if (subject != Subject.Any && Classify(source) != subject) return false;
        return keyword.Length == 0 || (await ReadText(source)).Contains(Normalize(keyword), StringComparison.Ordinal);
    }

    internal async Task<bool> HasFace(BitmapSource source)
    {
        using var bgra = Bitmap(source);
        using var gray = SoftwareBitmap.Convert(bgra, BitmapPixelFormat.Gray8);
        return (await detector!.DetectFacesAsync(gray)).Count > 0;
    }

    internal async Task<string> ReadText(BitmapSource source)
    {
        using var image = Bitmap(source);
        var result = await reader!.RecognizeAsync(image);
        return Normalize(result.Text);
    }

    internal Subject Classify(BitmapSource source)
    {
        // MobileNetV2: RGB, normalized channels, 224px center crop after resizing the short side to 256.
        const int side = 224, plane = side * side;
        int w = source.PixelWidth, h = source.PixelHeight;
        double scale = Math.Min(w,h) / 256.0;
        var data = Pixels(source);
        var values = new float[3 * plane];
        for (int y = 0; y < side; ++y)
        {
            int row = (int)(h * 0.5 + (y - 111.5) * scale);
            for (int x = 0; x < side; ++x)
            {
                int col = (int)(w * 0.5 + (x - 111.5) * scale);
                int j = (row * w + col) * 4, i = y * side + x;
                values[i] = (data[j+2] / 255f - .485f) / .229f;
                values[i+plane] = (data[j+1] / 255f - .456f) / .224f;
                values[i+2*plane] = (data[j] / 255f - .406f) / .225f;
            }
        }
        var binding = new LearningModelBinding(session!);
        using var tensor = TensorFloat.CreateFromArray(new long[]{1,3,side,side}, values);
        binding.Bind(model!.InputFeatures[0].Name, tensor);
        using var output = (TensorFloat)session!.Evaluate(binding,"").Outputs[model.OutputFeatures[0].Name];
        var logits = output.GetAsVectorView();
        float best = logits.Max();
        double total = 0, landscape = 0, food = 0, animal = 0;
        for (int i=0; i<logits.Count; ++i)
        {
            double weight = Math.Exp(logits[i] - best);
            total += weight;
            // ImageNet-1K food (excluding menus and drinks) and natural scene synsets.
            if (i <= 397) animal += weight;
            if (i is >= 924 and <= 969 or 504 or 567) food += weight;
            if (i is 970 or 972 or 973 or 975 or 976 or 977 or 978 or 979 or 980) landscape += weight;
        }
        if (landscape / total >= .23) return Subject.Landscape;
        if (food / total >= .25) return Subject.Food;
        if (animal / total >= .45) return Subject.Animal;
        return Subject.Any;
    }

    public void Dispose()
    {
        session?.Dispose();
        model?.Dispose();
    }
}
