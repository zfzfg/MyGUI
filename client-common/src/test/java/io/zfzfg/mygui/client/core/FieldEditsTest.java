package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldEditsTest {
    @Test
    void anUntouchedFieldFollowsTheServer() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        assertTrue(edits.incoming("f", "2", "1"));
        assertFalse(edits.isUnsaved("f", "2"));
    }

    /** A bound slider gets its value again with any change to the element, also when only its tooltip changed. */
    @Test
    void unsavedInputSurvivesARepeatedValue() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        assertFalse(edits.incoming("f", "1", "5"));
        assertTrue(edits.isUnsaved("f", "5"));
    }

    @Test
    void unsavedInputSurvivesANewValueUntilItIsSent() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        assertFalse(edits.incoming("f", "2", "5"));
        edits.sent("f", "5");
        assertFalse(edits.isUnsaved("f", "5"));
        assertTrue(edits.incoming("f", "7", "5"));
    }

    @Test
    void goingBackToTheServerValueIsNotUnsaved() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        assertTrue(edits.isUnsaved("f", "5"));
        assertFalse(edits.isUnsaved("f", "1"));
    }

    @Test
    void aRefusedValueIsUnsavedAgain() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.sent("f", "5");
        edits.refused("f");
        assertTrue(edits.isUnsaved("f", "5"));
        // A second refusal has nothing left to restore
        edits.refused("f");
        assertTrue(edits.isUnsaved("f", "5"));
    }

    /** A persist field is sent from the inputs loop and again from addPersisted; a refusal must still restore it. */
    @Test
    void aRepeatedSendOfTheSameValueStillRestoresOnRefusal() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.sent("f", "5");
        edits.sent("f", "5");
        edits.refused("f");
        assertTrue(edits.isUnsaved("f", "5"));
        assertFalse(edits.incoming("f", "7", "5"));
        assertTrue(edits.isUnsaved("f", "5"));
    }

    /** A refresh made before the server saw the click still carries the pre-send value; it must not overwrite the sent one. */
    @Test
    void aStaleRefreshBeforeTheClickAnswerKeepsTheSentValue() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.sent("f", "5");
        assertFalse(edits.incoming("f", "1", "5"));
        assertFalse(edits.isUnsaved("f", "5"));
        // The pending refusal is still there, so it marks the sent value unsaved again
        edits.refused("f");
        assertTrue(edits.isUnsaved("f", "5"));
    }

    @Test
    void aStaleRefreshDoesNotBlockANewServerValue() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.sent("f", "5");
        assertFalse(edits.incoming("f", "1", "5"));
        assertTrue(edits.incoming("f", "7", "5"));
        assertFalse(edits.isUnsaved("f", "7"));
    }

    /** The player moved the field on after sending: the pre-send value is not taken either, and the field stays unsaved. */
    @Test
    void thePreSendValueIsNotTakenAfterTheFieldMovedOn() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.sent("f", "5");
        assertFalse(edits.incoming("f", "1", "9"));
        assertTrue(edits.isUnsaved("f", "9"));
        edits.refused("f");
        assertTrue(edits.isUnsaved("f", "9"));
    }

    @Test
    void aFieldComingBackKeepsWhatWasKnown() {
        FieldEdits edits = new FieldEdits();
        edits.remember("f", "1");
        edits.remember("f", "9");
        assertTrue(edits.isUnsaved("f", "9"));
    }

    @Test
    void anUnknownFieldIsNeverUnsaved() {
        FieldEdits edits = new FieldEdits();
        assertFalse(edits.isUnsaved("f", "5"));
        assertTrue(edits.incoming("f", "2", "5"));
    }
}
