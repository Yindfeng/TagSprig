package app.tagsprig;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.GalleryLibrary.Photo;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoGridTest {
    private static List<Photo> samples() {
        List<Photo> items = new ArrayList<>();
        for (int i=0;i<10003;i++) {
            Photo p = new Photo();
            p.identity=p.name="sample-"+i;
            p.time=LocalDate.of(2026,12,1).minusDays(i/53).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            items.add(p);
        }
        return items;
    }

    @Test public void allDensitiesPreserveDatesOrderAndHitTargets() {
        for (PhotoRows r : PhotoRows.index(samples())) {
            assertEquals(r.columns>=8 ? "2026年12月" : "2026年12月1日",r.groups.get(0).title);
            for (int w : new int[]{720,1080,2400}) {
                float side = w/(float)r.columns;
                for (int i=0;i<r.count;i++) {
                    float x=(r.column(i)+.5f)*side, y=r.y(i,side,88)+side/2;
                    assertEquals(i,r.hit(x,y,side,88,false));
                }
                assertEquals(-1,r.hit(20,5,side,88,false));
                assertEquals(-1,r.hit(20,r.limit(side,88,0)+30,side,88,false));
            }
        }
        for (PhotoRows r : PhotoRows.index(Collections.emptyList())) {
            assertEquals(0,r.limit(100,80,1080),0);
            assertEquals(-1,r.hit(150,50,100,80,true));
        }
    }

    @Test public void resumeAtMiddleAndTapAfterRotation() {
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context context=inst.getTargetContext();
        SharedPreferences prefs=context.getSharedPreferences("test-grid",Context.MODE_PRIVATE);
        ExecutorService pool=Executors.newSingleThreadExecutor();
        List<Photo> photos=samples();
        int[] clicks={0};
        PhotoGrid.Actions actions=new PhotoGrid.Actions() {
            public void open(Photo p) { assertSame(photos.get(5050),p); clicks[0]++; }
            public void options(Photo p,int x,int y) { fail("unexpected long press"); }
        };
        try {
            inst.runOnMainSync(() -> {
                for (int l=0;l<PhotoRows.COLUMNS.length;l++) {
                    prefs.edit().putInt("photoDensity",l).apply();
                    PhotoGrid grid=new PhotoGrid(context,prefs,pool,actions);
                    Bundle state=new Bundle();
                    state.putString("photoAnchor","sample-5050");
                    state.putFloat("photoY",.5f);
                    grid.restore(state);
                    grid.layout(0,0,1080,1850);
                    grid.show(photos);
                    assertEquals(PhotoRows.COLUMNS[l],grid.columns());
                    float x=(PhotoRows.index(photos)[l].column(5050)+.5f)*1080/grid.columns();
                    assertEquals(5050,grid.hit(x,925));
                    long t=SystemClock.uptimeMillis();
                    for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                        MotionEvent e=MotionEvent.obtain(t,t,action,x,925,0);
                        grid.onTouchEvent(e);
                        e.recycle();
                    }
                    grid.layout(0,0,2050,810);
                    assertTrue(Math.abs(grid.hit(1000,405)-5050)<=grid.columns());
                    grid.clear();
                    assertEquals(-1,grid.hit(40,250));
                }
            });
            assertEquals(5,clicks[0]);
        } finally {
            pool.shutdownNow();
            prefs.edit().clear().apply();
        }
    }
}