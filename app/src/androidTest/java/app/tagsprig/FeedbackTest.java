package app.tagsprig;

import android.net.Uri;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;
import static org.junit.Assert.*;

public class FeedbackTest {
    @Test public void mailIsAnEditableTemplateWithoutAttachments() {
        String link = AboutApp.mail("2.1（42）").toString();
        assertTrue(link.startsWith("mailto:" + AboutApp.EMAIL + "?"));
        Uri params = Uri.parse("https://example.invalid/" + link.substring(link.indexOf('?')));
        assertEquals(new HashSet<>(Arrays.asList("subject", "body")), params.getQueryParameterNames());
        assertEquals("[TagSprig 拾序反馈] Android - 2.1（42）", params.getQueryParameter("subject"));
        String body = params.getQueryParameter("body");
        for (String field : new String[]{"问题描述：","复现步骤：","期望效果：","其他建议：",
                "应用版本：2.1（42）","操作系统：Android","系统版本："}) assertTrue(body.contains(field));
    }
}
