package com.reference.fileapi;

import com.reference.fileapi.scan.ClamAvScanner;
import com.reference.fileapi.scan.VirusScanner;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a fake clamd that implements the INSTREAM framing, so the protocol code is tested without ClamAV. */
class ClamAvScannerTest {

    private static int fakeClamd(String reply) throws Exception {
        ServerSocket server = new ServerSocket(0);
        Thread t = new Thread(() -> {
            try (server; Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                byte[] cmd = new byte[10];
                in.readFully(cmd);
                assertThat(new String(cmd, StandardCharsets.US_ASCII)).isEqualTo("zINSTREAM\0");
                int len;
                while ((len = in.readInt()) > 0) in.readFully(new byte[len]);
                OutputStream out = s.getOutputStream();
                out.write((reply + "\0").getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } catch (Exception ignored) { }
        });
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    private static Path file() throws Exception {
        Path p = Files.createTempFile("scan", ".bin");
        Files.write(p, new byte[200_000]);   // several 64 KiB chunks
        p.toFile().deleteOnExit();
        return p;
    }

    @Test
    void clean_file() throws Exception {
        int port = fakeClamd("stream: OK");
        assertThat(new ClamAvScanner("localhost", port, Duration.ofSeconds(5)).scan(file()).clean()).isTrue();
    }

    @Test
    void infected_file() throws Exception {
        int port = fakeClamd("stream: Eicar-Test-Signature FOUND");
        VirusScanner.Result r = new ClamAvScanner("localhost", port, Duration.ofSeconds(5)).scan(file());
        assertThat(r.clean()).isFalse();
        assertThat(r.threat()).isEqualTo("Eicar-Test-Signature");
    }

    @Test
    void scanner_down_is_reported_not_swallowed() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }   // nothing listens there now
        assertThatThrownBy(() -> new ClamAvScanner("localhost", port, Duration.ofSeconds(2)).scan(file()))
            .isInstanceOf(VirusScanner.ScannerUnavailableException.class);
    }
}
