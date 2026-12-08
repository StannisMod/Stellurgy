package com.github.stannismod.forge.testing.server;

import java.io.IOException;

/**
 * A typed edit of one binary file left by a stopped server. The harness owns the path, checks
 * the between-boots lifetime and applies the bytes; the consumer names the saved format.
 * Text files use {@link BetweenBootsEdit}, without decoding binary data as text.
 */
public interface BetweenBootsBinaryEdit {
    String file();
    byte[] edit(byte[] saved) throws IOException;
}
