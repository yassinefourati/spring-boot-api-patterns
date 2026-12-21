package com.reference.fileapi;

import com.reference.fileapi.application.FilePolicy;
import com.reference.fileapi.storage.ContentDisposition;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RangeAndPolicyTest {

    private static long[] range(String h, long size) throws Exception {
        Method m = Class.forName("com.reference.fileapi.api.FileController").getDeclaredMethod("parseRange", String.class, long.class);
        m.setAccessible(true);
        return (long[]) m.invoke(null, h, size);
    }

    @Test
    void ranges() throws Exception {
        assertThat(range("bytes=0-9", 100)).containsExactly(0, 9);
        assertThat(range("bytes=90-", 100)).containsExactly(90, 99);
        assertThat(range("bytes=-10", 100)).containsExactly(90, 99);
        assertThat(range("bytes=50-500", 100)).containsExactly(50, 99);
        assertThat(range("bytes=100-", 100)).isNull();            // 416
        assertThat(range("bytes=0-1,5-6", 100)).isEmpty();       // multiple ranges → full content
        assertThat(range("items=0-1", 100)).isEmpty();
    }

    private final FilePolicy policy = new FilePolicy(List.of("text/plain"), 3, DataSize.ofMegabytes(1));

    @Test
    void filenames_are_cleaned() {
        assertThat(policy.cleanFilename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(policy.cleanFilename("C:\\Users\\x\\report.pdf")).isEqualTo("report.pdf");
        assertThat(policy.cleanFilename("a\u0000b\nc.txt")).isEqualTo("abc.txt");
        assertThat(policy.cleanFilename("..")).isEqualTo("file");
        assertThat(policy.cleanFilename("x".repeat(300))).hasSize(255);
    }

    @Test
    void tags_are_validated() {
        assertThat(policy.cleanTags(List.of(" a ", "a", "b-1"))).containsExactly("a", "b-1");
        assertThatThrownBy(() -> policy.cleanTags(List.of("a", "b", "c", "d"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.cleanTags(List.of("no spaces"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void content_disposition_has_ascii_fallback_and_utf8() {
        String h = ContentDisposition.attachment("résumé \"final\".pdf");
        assertThat(h).startsWith("attachment; filename=\"r_sum_ 'final'.pdf\"");
        assertThat(h).contains("filename*=UTF-8''r%C3%A9sum%C3%A9%20%22final%22.pdf");
    }
}
