package com.reference.fileapi.scan;

import java.nio.file.Path;

public interface VirusScanner {

    record Result(boolean clean, String threat) {
        public static Result ok() { return new Result(true, null); }
        public static Result infected(String threat) { return new Result(false, threat); }
    }

    /** @throws ScannerUnavailableException when the scanner cannot give an answer */
    Result scan(Path file);

    class ScannerUnavailableException extends RuntimeException {
        public ScannerUnavailableException(String message, Throwable cause) { super(message, cause); }
    }
}
