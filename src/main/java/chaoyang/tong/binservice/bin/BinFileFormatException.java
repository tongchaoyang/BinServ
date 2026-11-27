package chaoyang.tong.binservice.bin;

import java.io.IOException;

/** The BIN file could not be parsed, for example because it is empty or its header has no prefix column. */
public class BinFileFormatException extends IOException {

    public BinFileFormatException(String message) {
        super(message);
    }
}
