using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Microsoft.ML.OnnxRuntime;

namespace TagSprig;

// One worker owns the session for a search. Only bounded, revision-keyed vectors survive it.
internal sealed class SemanticEngine : IDisposable
{
    private const int Edge = 224;
    private static readonly float[] Mean = [0.48145466f, 0.4578275f, 0.40821073f];
    private static readonly float[] Std = [0.26862954f, 0.26130258f, 0.27577711f];
    private readonly Dictionary<string, long> vocabulary = new(StringComparer.Ordinal);
    private readonly InferenceSession session;
    private readonly record struct Key(string Path, long Length, long Revision);
    private const int Capacity = 1024;
    private static readonly Dictionary<Key, float[]> Cache = [];
    private static readonly Queue<Key> Order = new();

    internal SemanticEngine(string modelDirectory)
    {
        long index = 0;
        // Unicode separators can themselves be vocabulary entries.
        foreach (var word in File.ReadLines(Path.Combine(modelDirectory, "vocab.txt")))
            vocabulary[word] = index++;
        using var options = new SessionOptions
        {
            IntraOpNumThreads = 2, InterOpNumThreads = 1, EnableCpuMemArena = false
        };
        session = new InferenceSession(Path.Combine(modelDirectory, "model_quantized.onnx"), options);
    }

    internal static void ClearCache()
    {
        lock (Cache) { Cache.Clear(); Order.Clear(); }
    }

    internal float[] Text(string phrase)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(phrase);
        // Expand ambiguous short labels only. Preserve descriptive phrases verbatim.
        phrase = phrase.Trim() switch
        {
            "人像" or "肖像" or "人物" or "人脸" or "人物肖像" or "人像照片" => "一张人物肖像，面部清晰可见",
            "风景" or "风光" => "一张自然风景照片",
            "美食" => "一张美食的照片",
            var description => description
        };
        return Infer(phrase, new float[3 * Edge * Edge]);
    }

    internal float[] Image(string path)
    {
        var file = new FileInfo(path);
        var key = new Key(file.FullName, file.Length, file.LastWriteTimeUtc.Ticks);
        lock (Cache)
            if (Cache.TryGetValue(key, out var cached)) return cached;
        var thumbnail = PhotoLibrary.LoadPreview(path, 448);
        const int plane = Edge * Edge;
        var pixels = new byte[plane * 3];
        var scaled = new TransformedBitmap(thumbnail, new ScaleTransform(
            (double)Edge / thumbnail.PixelWidth, (double)Edge / thumbnail.PixelHeight));
        var rgb = new FormatConvertedBitmap(scaled, PixelFormats.Rgb24, null, 0);
        rgb.CopyPixels(pixels, Edge * 3, 0);
        var input = new float[plane * 3];
        for (int channel = 0; channel < 3; channel++)
        {
            for (int i = 0; i < plane; i++)
                input[channel * plane + i] = (pixels[3 * i + channel] / 255f - Mean[channel]) / Std[channel];
        }
        var vector = Infer(null, input);
        lock (Cache)
        {
            if (Cache.TryAdd(key, vector)) Order.Enqueue(key);
            if (Order.Count > Capacity) Cache.Remove(Order.Dequeue());
        }
        return vector;
    }

    private float[] Infer(string? phrase, float[] pixels)
    {
        long[] ids = phrase == null ? [101, 102] : Tokens(phrase);
        long[] mask = new long[ids.Length];
        Array.Fill(mask, 1L);
        using var tokens = OrtValue.CreateTensorValueFromMemory(ids, [1, ids.Length]);
        using var attention = OrtValue.CreateTensorValueFromMemory(mask, [1, ids.Length]);
        using var image = OrtValue.CreateTensorValueFromMemory(pixels, [1, 3, Edge, Edge]);
        using var run = new RunOptions();
        using var result = session.Run(run, ["input_ids", "attention_mask", "pixel_values"],
            [tokens, attention, image], [phrase == null ? "image_embeds" : "text_embeds"]);
        var vector = result.First().GetTensorDataAsSpan<float>().ToArray();
        float length = MathF.Sqrt(Similarity(vector, vector));
        if (!(length > 0) || !float.IsFinite(length)) throw new InvalidDataException("增强模型未返回有效结果。");
        for (int i = 0; i < vector.Length; i++) vector[i] /= length;
        return vector;
    }

    // Match the Android encoder's WordPiece tokenization and 64-token input limit.
    private static readonly Regex Words = new(
        @"[\u3400-\u9FFF\uF900-\uFAFF]|[\p{L}-[\u3400-\u9FFF\uF900-\uFAFF]][\p{L}\p{N}-[\u3400-\u9FFF\uF900-\uFAFF]]*|\p{N}+|[^\s\p{C}]");

    private long[] Tokens(string phrase)
    {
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

    // Keep the display bands aligned with Android. A similarity is not a probability.
    internal static bool NearBest(float top, float score, bool byImage) =>
        score >= top - (byImage ? .10f : .03f);

    internal static float Similarity(float[] a, float[] b)
    {
        if (a.Length != b.Length) throw new ArgumentException("向量维度不一致。");
        float score = 0;
        for (int i = 0; i < a.Length; i++) score += a[i] * b[i];
        return score;
    }

    public void Dispose() => session.Dispose();
}
