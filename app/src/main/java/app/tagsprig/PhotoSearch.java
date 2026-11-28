package app.tagsprig;

import android.util.LruCache;
import java.io.IOException;
import java.util.*;
import ai.onnxruntime.OrtException;
import app.tagsprig.GalleryLibrary.Photo;

/** Called on a single search worker. The source list is newest first, also the tie breaker. */
final class PhotoSearch {
    private static final float MIN_SIMILARITY = .375f, NEAR_BEST = .035f;
    private final SemanticModel model;
    private final LruCache<String,float[]> phrases = new LruCache<>(32);
    PhotoSearch(SemanticModel model) { this.model = model; }

    static final class Results {
        final List<Photo> photos = new ArrayList<>();
        final Map<Photo,String> reasons = new HashMap<>();
        boolean modelUnavailable;
    }

    Results find(PhotoQuery query, List<Photo> library) {
        Results result = new Results();
        Map<Photo,Float> visual = new LinkedHashMap<>();
        float[] phrase = null;
        if (!query.semanticPrompt.isEmpty() && !library.isEmpty()) {
            phrase = phrases.get(query.semanticPrompt);
            if (phrase == null) {
                try {
                    phrase = model.text(query.semanticPrompt);
                    phrases.put(query.semanticPrompt, phrase);
                } catch (OrtException | IOException | RuntimeException ex) { result.modelUnavailable = true; }
            }
        }
        float best = MIN_SIMILARITY;
        for (Photo p : library) {
            PhotoFeatures f = p.features;
            if (!query.acceptsMetadata(p.time, p.screenshot, p.searchName) || !query.acceptsFeatures(f)) continue;
            boolean annotated = !query.words.isEmpty() && !p.annotation.isEmpty()
                    && query.words.stream().allMatch(PhotoQuery.normalize(p.annotation)::contains);
            if (annotated || query.matchesWords(p.searchName, f)) {
                result.photos.add(p);
                if (annotated) result.reasons.put(p, "自定义词");
                else if (query.hasText) result.reasons.put(p, "图中文字");
                else if (!query.nameOnly.isEmpty()) result.reasons.put(p, "文件名命中");
                else if (!query.words.isEmpty()) result.reasons.put(p,
                        query.words.stream().allMatch(p.searchName::contains) ? "文件名命中" : "文字命中");
            } else if (phrase != null && f != null) {
                float score = f.similarity(phrase);
                if (score >= MIN_SIMILARITY) {
                    visual.put(p, score);
                    best = Math.max(best, score);
                }
            }
        }
        float cutoff = best - NEAR_BEST;
        visual.entrySet().stream().filter(e -> e.getValue() >= cutoff)
                .sorted(Map.Entry.<Photo,Float>comparingByValue().reversed()).forEachOrdered(e -> {
                    result.photos.add(e.getKey());
                    result.reasons.put(e.getKey(), "画面相似");
                });
        return result;
    }
}
