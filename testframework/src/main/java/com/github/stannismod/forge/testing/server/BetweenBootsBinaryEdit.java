package com.github.stannismod.forge.testing.server;

/** A typed edit of a binary save file, applied only while its server is stopped. */
public interface BetweenBootsBinaryEdit {
    String file();
    byte[] edit(byte[] saved) throws java.io.IOException;
}
