package app.tagsprig;

import android.app.Activity;
import android.content.IntentSender;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import app.tagsprig.GalleryLibrary.Photo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Prepare recoverable copies before requesting one system confirmation for the batch. */
final class PickTrash {
    static final int REQUEST = 614;
    private final PickActivity host;
    private final LocalPhotos store;
    private final ArrayList<String> copies = new ArrayList<>(), imports = new ArrayList<>();

    PickTrash(PickActivity host, Bundle saved) {
        this.host = host;
        store = LocalPhotos.get(host);
        if (saved != null) {
            copies.addAll(saved.getStringArrayList("copies"));
            imports.addAll(saved.getStringArrayList("imports"));
        }
    }

    Bundle save() {
        Bundle b = new Bundle();
        b.putStringArrayList("copies", copies);
        b.putStringArrayList("imports", imports);
        return b;
    }

    void start(List<Photo> selection) {
        LocalPhotos.transfers.execute(() -> {
            ArrayList<Uri> media = new ArrayList<>();
            try {
                for (Photo p : selection) {
                    if (host.isDestroyed()) throw new IOException();
                    if (p.localId != null) imports.add(p.localId);
                    else {
                        copies.add(store.copy(p.uri, p));
                        if (!p.document) media.add(p.uri);
                    }
                }
                for (Photo p : selection) {
                    if (p.localId != null) continue;
                    Photo check = new Photo();
                    check.original = p.uri;
                    check.originalKey = p.identity;
                    if (store.originalState(check) != 0) throw new IOException();
                }
                host.runOnUiThread(() -> request(media));
            } catch (IOException | RuntimeException failed) {
                finish(false, "无法备份照片，请检查可用空间和照片访问权限");
            }
        });
    }

    private void request(ArrayList<Uri> media) {
        if (host.isDestroyed() || host.isFinishing()) {
            finish(false, "已取消");
            return;
        }
        if (media.isEmpty()) {
            finish(true, "");
            return;
        }
        try {
            IntentSender sender = MediaStore.createTrashRequest(host.getContentResolver(), media, true)
                    .getIntentSender();
            host.startIntentSenderForResult(sender, REQUEST, null, 0, 0, 0);
            host.waiting(this);
        } catch (IntentSender.SendIntentException | RuntimeException e) {
            finish(false, "无法打开系统回收确认");
        }
    }

    void result(int code) {
        finish(code == Activity.RESULT_OK, "已取消，保留挑片结果");
    }

    private void finish(boolean approved, String notice) {
        LocalPhotos.transfers.execute(() -> {
            try {
                if (approved) {
                    SQLiteDatabase db = store.getWritableDatabase();
                    db.beginTransaction();
                    try {
                        for (String id : copies) store.move(id, LocalPhotos.BIN);
                        for (String id : imports) store.move(id, LocalPhotos.BIN);
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                } else {
                    for (String id : copies) store.discard(id);
                }
                host.runOnUiThread(() -> host.completed(approved, approved ? "已移入最近回收" : notice));
            } catch (RuntimeException failed) {
                // Leave pending copies available to LocalPhotos.reconcile().
                host.runOnUiThread(() -> host.completed(true, "回收记录未能同步，请检查系统回收站"));
            }
        });
    }
}
