package io.zfzfg.mygui.api;

import java.util.List;

/**
 * @param version  version players see after this call, 0 when nothing was installed
 * @param problems readable reasons for {@link Status#REJECTED} and {@link Status#CONFLICT}, and what an update dropped
 */
public record InstallResult(Status status, int version, List<String> problems) {
    public enum Status {
        INSTALLED,
        /** Same file as last time. */
        UNCHANGED,
        /** New file merged with the admin's allowed changes. */
        UPDATED,
        /** The merged result was invalid, so the plugin's file went live. The admin's version stays in the history. */
        UPDATED_WITHOUT_CHANGES,
        /** A GUI with this id exists and belongs to no plugin or another one. It was not touched. */
        CONFLICT,
        /** The file is invalid or its id lacks the namespace. */
        REJECTED,
        /** {@code providers.skip-install} names this plugin. */
        SKIPPED
    }
}
