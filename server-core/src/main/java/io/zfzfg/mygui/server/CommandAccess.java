package io.zfzfg.mygui.server;

/** Result of checking the first token of a command against the platform's command map. */
public enum CommandAccess {
    OK,
    UNKNOWN,
    DENIED
}
