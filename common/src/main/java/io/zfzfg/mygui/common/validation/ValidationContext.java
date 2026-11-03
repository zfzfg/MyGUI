package io.zfzfg.mygui.common.validation;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * What the validator may ask its surroundings. A null field means "can't know, accept anything": the client has no
 * knowledge of templates, handlers or plugin values, so the server decides those on save.
 *
 * @param handlerExists takes {@code namespace:action}
 * @param extKnown      takes the namespace of {@code {ext:<namespace>.<key>}}
 */
public record ValidationContext(Predicate<String> actionExists, Predicate<String> guiExists, BooleanSupplier papiAvailable,
                                Predicate<String> papiAllowed, Predicate<String> sourceExists,
                                Predicate<String> handlerExists, Predicate<String> extKnown) {
    public static ValidationContext of(Predicate<String> actionExists, Predicate<String> guiExists) {
        return new ValidationContext(actionExists, guiExists, null, null, null, null, null);
    }
}
