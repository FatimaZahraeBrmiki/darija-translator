package ma.darija.translator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineTranslationServiceTest {

    private final OfflineTranslationService service = new OfflineTranslationService();

    private TranslationResult translate(String text) throws TranslationException {
        return service.translate(new TranslationCommand(text, "auto", "ary"));
    }

    @Test
    void translatesKnownPhrases() throws Exception {
        assertTrue(translate("Good morning").translation().contains("صباح"));
        assertTrue(translate("I love Morocco").translation().contains("المغرب"));
        assertTrue(translate("Thank you").translation().contains("شكرا"));
    }

    @Test
    void translatesPunctuatedDemoSentences() throws Exception {
        assertEquals("صباح الخير! كيداير؟", translate("Good morning! How are you?").translation());
        assertEquals("شكرا بزاف، صاحبي", translate("Thank you very much, my friend.").translation());
        assertEquals("بغيت نشري تذكرة لمراكش", translate("I want to buy a ticket to Marrakech.").translation());
    }

    @Test
    void keepsQuestionPunctuationInArabic() throws Exception {
        String result = translate("Where is the train station?").translation();
        assertTrue(result.endsWith("؟"), result);
    }

    @Test
    void understandsIdiomsAsMeaningsNotWords() throws Exception {
        assertEquals("الله يعاون!", translate("Break a leg!").translation());
        assertEquals("الشتا كتصب", translate("It's raining cats and dogs.").translation());
        assertEquals("واش كتضحك عليا؟", translate("You're pulling my leg.").translation());
        assertEquals("غالي بزاف", translate("It costs an arm and a leg.").translation());
    }

    @Test
    void expandsContractionsBeforeMatching() throws Exception {
        assertEquals("ما نقدرش نصبر!", translate("I can't wait!").translation());
        assertEquals("غادي نتأخر شوية", translate("I'm gonna be a bit late.").translation());
        assertEquals("ما تسلمش دابا", translate("Don't give up now.").translation());
    }

    @Test
    void preservesPunctuationOfKnownPhrases() throws Exception {
        assertEquals("بعيد ما شفتك!", translate("Long time no see!").translation());
        assertEquals("واش نتا جاد؟", translate("Are you serious?").translation());
    }

    @Test
    void neverComposesAWordByWordSentence() throws Exception {
        // Word-level composition used to emit mixed Arabic/English output such as "بغيت pizza و الما".
        TranslationResult result = translate("I want pizza and water");
        assertEquals("I want pizza and water", result.translation());
        assertTrue(result.notice().contains("No reliable phrasebook entry"), result.notice());
    }

    @Test
    void returnsTheSourceUnchangedRatherThanInventingASentence() throws Exception {
        TranslationResult result = translate("The quarterly synergy roadmap needs alignment.");
        assertEquals("The quarterly synergy roadmap needs alignment.", result.translation());
        assertTrue(result.notice().contains("No reliable phrasebook entry"), result.notice());
    }

    @Test
    void flagsTheOfflineDemo() throws Exception {
        TranslationResult result = translate("Hello");
        assertEquals("offline-demo", result.provider());
        assertEquals("phrasebook-v2", result.model());
        assertFalse(result.fallback());
        assertTrue(result.notice().contains("Offline dictionary"));
        assertTrue(result.notice().contains("not LLM translation"));
    }

    @Test
    void leavesUnknownWordsUntouched() throws Exception {
        TranslationResult result = translate("Xylophone");
        assertTrue(result.translation().contains("Xylophone"));
        assertTrue(result.notice().contains("No reliable phrasebook entry"));
    }

    @Test
    void isDeterministic() throws Exception {
        String first = translate("That exam was a piece of cake.").translation();
        String second = translate("That exam was a piece of cake.").translation();
        assertEquals(first, second);
    }
}
