package com.reference.fileapi.scan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * clamd INSTREAM protocol over TCP: "zINSTREAM\0", then chunks of [4-byte big-endian length][bytes],
 * then a zero-length chunk. Reply: "stream: OK" or "stream: <signature> FOUND" (or "... ERROR").
 */
public class ClamAvScanner implements VirusScanner {

    private static final Logger log = LoggerFactory.getLogger(ClamAvScanner.class);
    private static final int CHUNK = 64 * 1024;

    private final String host;
    private final int port;
    private final Duration timeout;

    public ClamAvScanner(String host, int port, Duration timeout) {
        this.host = host;
        this.port = port;
        this.timeout = timeout;
    }

    @Override
    public Result scan(Path file) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), (int) Math.min(timeout.toMillis(), 5000));
            socket.setSoTimeout((int) timeout.toMillis());
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[CHUNK];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.writeInt(n);
                    out.write(buf, 0, n);
                }
            }
            out.writeInt(0);
            out.flush();
            String reply = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).replace("\0", "").trim();
            if (reply.endsWith("OK")) return Result.ok();
            if (reply.endsWith("FOUND")) {
                String threat = reply.replaceFirst("^stream:\\s*", "").replaceFirst("\\s*FOUND$", "");
                log.warn("ClamAV detected {}", threat);
                return Result.infected(threat);
            }
            throw new ScannerUnavailableException("Unexpected ClamAV reply: " + reply, null);   // e.g. size limit exceeded
        } catch (IOException e) {
            throw new ScannerUnavailableException("ClamAV unreachable at " + host + ":" + port + " (" + e.getMessage() + ")", e);
        }
    }
}
