package io.zfzfg.mygui.common.validation;

/**
 * Ein Problem in einer GUI-Definition.
 *
 * @param elementId betroffenes Element oder {@code null} für die ganze GUI
 * @param key       Übersetzungsschlüssel ({@code mygui.validation.*})
 * @param args      Argumente für den Übersetzungstext
 */
public record ValidationIssue(String elementId, String key, Object... args) {
    @Override
    public String toString() {
        return (elementId == null ? "" : elementId + ": ") + key;
    }
}
