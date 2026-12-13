package io.zfzfg.mygui.api;

import java.util.List;

/**
 * @param version  the new released version for {@link Status#INSTALLED}, {@link Status#UPDATED} and
 *                 {@link Status#UPDATED_WITHOUT_CHANGES}; the currently released version for
 *                 {@link Status#UNCHANGED} and for the too-many-versions {@link Status#REJECTED}
 *                 (0 when no version is released yet, in both cases); and 0 for {@link Status#SKIPPED},
 *                 for {@link Status#CONFLICT} and for every other {@link Status#REJECTED} — even when a
 *                 released GUI with that id already exists and players still see it, so 0 must not be
 *                 read as "no GUI is live"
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
        /**
         * The file is invalid, too large or its id lacks the namespace; the server already holds
         * the maximum of 512 GUIs and a new GUI cannot be installed; or the GUI could not be
         * stored ({@code Could not store the GUI: ...}). Each of these returns {@code version() 0}.
         * The too-many-versions case instead returns the currently released version (0 if none).
         */
        REJECTED,
        /**
         * {@code providers.skip-install} names this plugin. Returned without checking the file
         * at all while the plugin is listed there, so even a null, invalid or access-broken
         * file returns SKIPPED silently.
         */
        SKIPPED
    }
}
