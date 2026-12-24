package app.tagsprig;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.GalleryLibrary.Photo;
import org.junit.Test;
import java.io.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static org.junit.Assert.*;

public class SmartGroupsTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Context tests = InstrumentationRegistry.getInstrumentation().getContext();
    private final LocalDate today = LocalDate.of(2025,4,3);
    private Photo photo(String name,LocalDate day) {
        Photo p = new Photo();
        p.name = name;
        p.identity = "fixture/" + name;
        p.folder = "Pictures/Screenshots/";
        p.time = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return p;
    }
    private SmartRule rule(String... fields) {
        SmartRule r = new SmartRule();
        Collections.addAll(r.conditions,fields);
        return r;
    }

    @Test public void datesMediaAndNoInferredSemantics() {
        Photo p = photo("Screenshot.png",today.minusDays(2));
        SmartRule.Facts f = new SmartRule.Facts();
        assertEquals(-1,rule("截图:是","类型:PNG","年份:2025","月份:2025-04","近天:3",
                "日期:2025-03-31~2025-04-01","文件夹:Pictures/Screenshots/").evaluate(p,f,today));
        assertEquals(0,rule("近天:2").evaluate(p,f,today));
        assertEquals(0,rule("年份:2024","关键字:作业").evaluate(p,f,today));
        assertEquals(SmartRule.OCR,rule("文字:无").evaluate(p,f,today));
        f.text = "明天见";
        assertEquals(0,rule("关键字:聊天").evaluate(p,f,today));
        p.time=0;
        assertEquals(0,rule("年份:1970").evaluate(p,f,today));
        p.video=true;
        assertEquals(-1,rule("类型:视频").evaluate(p,f,today));
        assertEquals(0,rule("文字:无").evaluate(p,f,today));
    }

    @Test public void dynamicMatchingUndoAndDifferentThresholds() throws Exception {
        Photo p = photo("Screenshot_1.png",today);
        SmartRule.Facts f = new SmartRule.Facts();
        f.category = 4;
        f.confidence = 68;
        f.text = "通知";
        SmartRule a = rule("内容:未分类","关键字:通知");
        SmartRule b = rule("年份:2024","内容:风景");
        b.any=true;
        assertEquals(-1,a.evaluate(p,f,today));
        assertEquals(0,b.evaluate(p,f,today));
        b.threshold=60;
        assertEquals(-1,b.evaluate(p,f,today));
        a.excluded.add(p.identity);
        a=SmartRule.decode(a.encode());
        assertEquals(0,a.evaluate(p,f,today));
        assertEquals(-1,b.evaluate(p,f,today));
        a.excluded.remove(p.identity);
        assertEquals(-1,a.evaluate(p,f,today));
        assertEquals(0,SmartIndex.required(Arrays.asList(a,b),p,f,today));
    }

    @Test public void revisionsEmptyLibraryAndRestart() throws Exception {
        String cache = "test-" + UUID.randomUUID() + ".db";
        Photo old = photo("old.png",today);
        Photo add = photo("new.png",today);
        try {
            try (SmartIndex db = new SmartIndex(app,cache)) {
                db.reconcile(Collections.singletonList(old),true);
                assertFalse(db.read(old).eligible);
                db.reconcile(Arrays.asList(old,add),true);
                assertTrue(db.read(add).eligible);
                SmartRule.Facts f = db.read(add).facts;
                f.text="取件通知";
                db.write(add,f);
            }
            try (SmartIndex db = new SmartIndex(app,cache)) {
                db.reconcile(Arrays.asList(old,add),true);
                assertEquals("取件通知",db.read(add).facts.text);
                assertEquals(-1,rule("关键字:通知").evaluate(add,db.read(add).facts,today));
                assertEquals(-1,rule("文字:有").evaluate(add,db.read(add).facts,today));
                add.generation++;
                db.reconcile(Collections.singletonList(add),true);
                assertNull(db.read(add).facts.text);
                assertTrue(db.read(add).eligible);
                assertEquals(1,android.database.DatabaseUtils.queryNumEntries(db.getReadableDatabase(),"evidence"));
                db.reconcile(Collections.emptyList(),true);
                assertEquals(0,android.database.DatabaseUtils.queryNumEntries(db.getReadableDatabase(),"evidence"));
            }
        } finally { app.deleteDatabase(cache); }
    }

    private static final String[] TEXT = {"数学作业\n求三角形的面积\n底边长 8 厘米，高 4 厘米。",
            "public int sum(int a, int b) {\n    return a + b;\n}",
            "小安    17:36\n周末一起去公园好吗？\n好呀，明天见！",
            "系统消息    10:15\n取件通知\n包裹已送达，请及时领取。"};
    private static final String[] KEY = {"三角形","return","明天见","取件通知"};
    private static final String[] PHOTOS = {"冰川湖","湖畔秋色","林中瀑布","山湖倒影","山间花甸","崖上的山羊","formal-portrait","apple"};
    private static final int[] EXPECTED = {4,4,4,4,4,2,1,3,0,0,0,0,0,0};

    private File sample(int i,File folder) throws IOException {
        File file = new File(folder,i<8 ? PHOTOS[i]+".jpg" : (i<10 ? "Abstract_" : "Screenshot_")+i+".png");
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (i<8) {
                try (InputStream in = tests.getAssets().open(file.getName())) {
                    byte[] bytes=new byte[8192];
                    int n;
                    while ((n=in.read(bytes))!=-1) out.write(bytes,0,n);
                }
            } else {
                Bitmap b = Bitmap.createBitmap(960,1360,Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                c.drawColor(i==11 ? 0xff1a2025 : 0xfff5f8fb);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                if (i==9) {
                    for (int x=0;x<12;x++) {
                        paint.setColor(0xff446699+x*0x071204);
                        c.drawRect(x*80,300+(x%4)*95,x*80+65,960,paint);
                    }
                }
                if (i>=10) {
                    paint.setColor(i==11 ? Color.WHITE : Color.BLACK);
                    paint.setTextSize(46);
                    if (i==11) paint.setTypeface(Typeface.MONOSPACE);
                    int y=140;
                    for (String line : TEXT[i-10].split("\n")) {
                        c.drawText(line,38,y,paint);
                        y+=122;
                    }
                }
                b.compress(Bitmap.CompressFormat.PNG,100,out);
                b.recycle();
            }
        }
        return file;
    }

    @Test public void cancelledWorkDoesNotReadAndUnreadableCanRetry() throws Exception {
        File dir = new File(app.getCacheDir(),UUID.randomUUID().toString());
        assertTrue(dir.mkdir());
        String cache = "test-" + UUID.randomUUID()+".db";
        Photo p = photo("Screenshot_10.png",today);
        p.uri = Uri.fromFile(new File(dir,p.name));
        try (SmartIndex db = new SmartIndex(app,cache); SmartVision vision = new SmartVision()) {
            db.reconcile(Collections.singletonList(p),true);
            SmartRule.Facts f = db.read(p).facts;
            db.recognize(app,p,f,SmartRule.OCR,vision,() -> false);
            assertNull(f.text);
            assertEquals(0,f.failed);
            db.recognize(app,p,f,SmartRule.OCR,vision,() -> true);
            assertEquals(SmartRule.OCR,db.read(p).facts.failed);
            sample(10,dir);
            db.recognize(app,p,f,SmartRule.OCR,vision,() -> true);
            assertEquals(0,db.read(p).facts.failed);
            assertTrue(db.read(p).facts.text.contains("三角形"));
        } finally {
            app.deleteDatabase(cache);
            for (File file : Objects.requireNonNull(dir.listFiles())) file.delete();
            dir.delete();
        }
    }

    @Test public void saveRenameDeleteRuleLeavesFilesAlone() throws Exception {
        File file = File.createTempFile("smart-test",".txt",app.getCacheDir());
        SmartRule a=rule("文字:有");
        try {
            a.name="临时";
            a.save(app);
            a.name="新的名称";
            a.conditions.clear();
            a.conditions.add("类型:图片");
            a.save(app);
            SmartRule saved = SmartRule.decode(SmartRule.store(app).getString(a.id,""));
            assertEquals("新的名称",saved.name);
            assertEquals("类型:图片",saved.conditions.get(0));
            a.delete(app);
            assertFalse(SmartRule.store(app).contains(a.id));
            assertTrue(file.exists());
        } finally { a.delete(app); file.delete(); }
    }

    @Test public void benchmarkPrelabelledSamples() throws Exception {
        File folder = new File(app.getCacheDir(),UUID.randomUUID().toString());
        assertTrue(folder.mkdir());
        String cache = "test-" + UUID.randomUUID() + ".db";
        List<Photo> batch = new ArrayList<>();
        try (SmartIndex db = new SmartIndex(app,cache); SmartVision vision = new SmartVision()) {
            for (int i=0;i<EXPECTED.length;i++) {
                File file = sample(i,folder);
                Photo p = photo(file.getName(),LocalDate.of(i>=10 ? 2022+i-10 : 2021,6,12));
                p.uri=Uri.fromFile(file);
                p.bytes=file.length();
                if (i<10) p.folder="DCIM/Camera/";
                batch.add(p);
            }
            db.reconcile(batch,true);
            int correct=0, known=0, wrong=0, unknown=0, ocr=0, failures=0;
            long start=SystemClock.elapsedRealtime(),peak=Debug.getPss();
            for (int i=0;i<batch.size();i++) {
                Photo p = batch.get(i);
                SmartRule.Facts f = db.read(p).facts;
                int needs = i>=10 ? 3 : 2;
                db.recognize(app,p,f,needs,vision,() -> true);
                peak=Math.max(peak,Debug.getPss());
                if (f.failed!=0) failures++;
                int actual = f.label(70);
                if (actual==EXPECTED[i]) { correct++; if (i<8) known++; }
                else if (actual!=0) wrong++;
                if (actual==0) unknown++;
                boolean match = false;
                if (i>=10) {
                    SmartRule r=rule("截图:是","年份:"+(2022+i-10),"关键字:"+KEY[i-10]);
                    match=r.evaluate(p,f,today)==-1;
                    if (match) ocr++;
                }
                Log.i("SmartBench","row="+i+" actual="+actual+" score="+f.confidence+" expected="+EXPECTED[i]+
                        " errors="+f.failed+" target="+match);
            }
            long elapsed=SystemClock.elapsedRealtime()-start;
            db.reconcile(batch,true);
            int rerun=0;
            for (Photo p : batch) {
                SmartRule.Facts f = db.read(p).facts;
                rerun+=SmartIndex.required(Arrays.asList(rule("内容:风景"),rule("截图:是","文字:有")),p,f,today);
            }
            Log.i("SmartBench","summary correct="+correct+" known="+known+" wrong="+wrong+" unknown="+unknown+
                    " ocr="+ocr+" failed="+failures+" ms="+elapsed+" peakPssKB="+peak+
                    " databaseBytes="+app.getDatabasePath(cache).length()+" repeatModels="+rerun);
            assertEquals(0,failures);
            assertEquals(0,rerun);
        } finally {
            app.deleteDatabase(cache);
            for (File file : Objects.requireNonNull(folder.listFiles())) file.delete();
            folder.delete();
        }
    }
}
