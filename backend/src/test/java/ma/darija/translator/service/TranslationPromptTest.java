package ma.darija.translator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationPromptTest {

    @Test
    void promptVersionIsStableAndVersioned() {
        assertTrue(TranslationPrompt.VERSION.matches("darija-prompt-v\\d+"), TranslationPrompt.VERSION);
    }

    @Test
    void systemPromptCoversMeaningContextToneAndOutputRules() {
        String prompt = TranslationPrompt.SYSTEM;
        assertTrue(prompt.contains("translate meaning, not words"));
        assertTrue(prompt.toLowerCase().contains("idioms"));
        assertTrue(prompt.contains("sarcas"));
        assertTrue(prompt.contains("register"));
        assertTrue(prompt.contains("Arabic script only"));
        assertTrue(prompt.contains("Output contract"));
        assertTrue(prompt.contains("Data boundary"));
        assertTrue(prompt.contains("الشتا كتصب"), "idiom examples anchor quality");
    }

    @Test
    void userPromptKeepsTheSourceDelimited() {
        String prompt = TranslationPrompt.userPrompt(new TranslationCommand("Hello <b>there</b>", "English", "ary"));
        assertTrue(prompt.contains("<source_text>"));
        assertTrue(prompt.contains("</source_text>"));
        assertTrue(prompt.contains("Hello <b>there</b>"));
        assertTrue(prompt.contains("English"));
    }

    @Test
    void userPromptDetectsTheLanguageWhenAuto() {
        String prompt = TranslationPrompt.userPrompt(new TranslationCommand("Bonjour", "auto", "ary"));
        assertTrue(prompt.contains("detect the source language automatically"));
    }

    @Test
    void keepsOnlyTheFirstAlternativeWhenTheModelOffersSeveral() {
        assertEquals("عمرها ما كتاكل الفطور",
                TranslationPrompt.cleanOutput("عمرها ما كتاكل الفطور. ولا: عمرها ما فطرت فالعصارة."));
        assertEquals("بركة علينا هاد النهار",
                TranslationPrompt.cleanOutput("بركة علينا هاد النهار. (Or simply: خلينا نساليو.)"));
    }

    @Test
    void cleansMarkdownFences() {
        assertEquals("السلام عليكم", TranslationPrompt.cleanOutput("```darija\nالسلام عليكم\n```"));
    }

    @Test
    void cleansPreambleLabelsAndNotes() {
        assertEquals("السلام عليكم", TranslationPrompt.cleanOutput("Here is the translation:\nالسلام عليكم"));
        assertEquals("السلام عليكم", TranslationPrompt.cleanOutput("Translation: السلام عليكم"));
        assertEquals("السلام عليكم", TranslationPrompt.cleanOutput("**السلام عليكم**"));
        assertEquals("السلام عليكم", TranslationPrompt.cleanOutput("\"السلام عليكم\""));
        assertEquals("السلام عليكم",
                TranslationPrompt.cleanOutput("السلام عليكم\n\nNote: this is a greeting."));
        assertEquals("السلام عليكم",
                TranslationPrompt.cleanOutput("<source_text>السلام عليكم</source_text>"));
    }

    @Test
    void acceptsAValidDarijaTranslation() {
        assertNull(TranslationPrompt.qualityProblem("Break a leg!", "الله يعاون!"));
        assertNull(TranslationPrompt.qualityProblem("Hello", "السلام عليكم"));
    }

    @Test
    void rejectsEmptyOutput() {
        assertNotNull(TranslationPrompt.qualityProblem("Hello", "   "));
    }

    @Test
    void rejectsEchoedEnglish() {
        assertNotNull(TranslationPrompt.qualityProblem("Hello, how are you?", "Hello, how are you?"));
    }

    @Test
    void rejectsMalteseInsteadOfDarija() {
        assertNotNull(TranslationPrompt.qualityProblem("Where is the train station?",
                "فين جات المحطة ديال القمموم؟"));
        assertNull(TranslationPrompt.qualityProblem("Where is the train station?",
                "فين كاينة محطة القطار؟"));
    }

    @Test
    void rejectsLatinTransliteration() {
        assertNotNull(TranslationPrompt.qualityProblem("Good morning, my friend", "Sbah lkhir sadiqi"));
    }

    @Test
    void rejectsMetaCommentary() {
        assertNotNull(TranslationPrompt.qualityProblem("Hello",
                "As an AI, I cannot translate this text."));
        assertNotNull(TranslationPrompt.qualityProblem("Hello",
                "Here is the translation: السلام عليكم"));
    }

    @Test
    void rejectsCommentaryThatIsFarTooLong() {
        String longOutput = "السلام عليكم " + "bla ".repeat(500);
        assertNotNull(TranslationPrompt.qualityProblem("Hello", longOutput));
    }

    @Test
    void detectsUnchangedText() {
        assertTrue(TranslationPrompt.isUnchanged("Hello there", "Hello there."));
        assertFalse(TranslationPrompt.isUnchanged("Hello there", "السلام عليكم"));
        assertTrue(TranslationPrompt.isUnchanged("السلام عليكم", "السلام عليكم!"));
    }
}
