package ma.darija.translator.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic offline phrasebook used when no LLM API key is configured, or as a resilience fallback.
 *
 * <p>Linguistic scope: a curated phrasebook of greetings, travel phrases, everyday expressions and common idioms.
 * It does not understand context, sarcasm or free-form paragraphs, and it says so in every response notice. Unknown
 * sentences are returned unchanged with an explicit notice: a word-by-word gloss produced mixed Arabic/English,
 * ungrammatical output ("أنا كيعجبني نشري ticket مراكش"), which is worse than honest failure.</p>
 *
 * <p>All behaviour is deterministic, so the offline provider can be pinned by automated tests and used in CI or in the
 * five-minute demonstration without an API key or network access.</p>
 */
public final class OfflineTranslationService implements TranslationService {

    private static final Pattern PHRASE_SEPARATORS =
            Pattern.compile("[.,!?;:،؛؟…\"“”«»()\\[\\]{}\\-/]+");
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{M}\\p{N}']+|[^\\p{L}\\p{M}\\p{N}']+");
    private static final Set<String> DROPPED_WORDS = Set.of(
            "the", "a", "an", "is", "are", "am", "was", "were", "be", "been", "being", "do", "does", "did",
            "will", "would", "should", "of", "to", "at", "by", "there");
    private static final int MAX_WORD_LEVEL_TOKENS = 12;
    private static final double MIN_COVERAGE = 0.7;

    private static final String BASE_NOTICE =
            "Offline dictionary (phrasebook v2) — not LLM translation. Curated phrases only; "
                    + "set GEMINI_API_KEY for full-quality Darija.";
    private static final String PARTIAL_NOTICE = " Simple word-level approximation; verify it with a native speaker.";
    private static final String UNTRANSLATED_NOTICE = " No reliable phrasebook entry for this sentence, so the "
            + "original text is returned unchanged. Set GEMINI_API_KEY for the real translation.";
    private static final String UNKNOWN_WORDS_NOTICE = " Unknown words were left unchanged.";

    private static final Map<String, String> PHRASES = new LinkedHashMap<>();
    private static final Map<String, String> WORDS = new LinkedHashMap<>();
    private static final Map<String, String> CONTRACTIONS = Map.ofEntries(
            Map.entry("i'm", "i am"), Map.entry("i've", "i have"), Map.entry("i'll", "i will"),
            Map.entry("i'd", "i would"), Map.entry("you're", "you are"), Map.entry("you've", "you have"),
            Map.entry("you'll", "you will"), Map.entry("we're", "we are"), Map.entry("we've", "we have"),
            Map.entry("they're", "they are"), Map.entry("they've", "they have"), Map.entry("he's", "he is"),
            Map.entry("she's", "she is"), Map.entry("it's", "it is"), Map.entry("that's", "that is"),
            Map.entry("there's", "there is"), Map.entry("what's", "what is"), Map.entry("let's", "let us"),
            Map.entry("don't", "do not"), Map.entry("doesn't", "does not"), Map.entry("didn't", "did not"),
            Map.entry("can't", "cannot"), Map.entry("cannot", "cannot"), Map.entry("won't", "will not"),
            Map.entry("wouldn't", "would not"), Map.entry("shouldn't", "should not"), Map.entry("couldn't", "could not"),
            Map.entry("isn't", "is not"), Map.entry("aren't", "are not"), Map.entry("wasn't", "was not"),
            Map.entry("weren't", "were not"), Map.entry("haven't", "have not"), Map.entry("hasn't", "has not"),
            Map.entry("hadn't", "had not"), Map.entry("gonna", "going to"), Map.entry("wanna", "want to"),
            Map.entry("gotta", "have to"), Map.entry("kinda", "kind of"));

    static {
        // Greetings and everyday expressions
        phrase("hello", "السلام عليكم");
        phrase("hi", "أهلا");
        phrase("hey", "أهلا");
        phrase("good morning", "صباح الخير");
        phrase("good morning how are you", "صباح الخير! كيداير؟");
        phrase("good afternoon", "مسا الخير");
        phrase("good evening", "مسا الخير");
        phrase("good night", "تصبح على خير");
        phrase("welcome", "مرحبا");
        phrase("thank you", "شكرا بزاف");
        phrase("thanks", "شكرا");
        phrase("thank you very much", "شكرا بزاف");
        phrase("thank you very much my friend", "شكرا بزاف، صاحبي");
        phrase("thank you from the bottom of my heart", "شكرا بزاف من قلبي");
        phrase("my friend", "صاحبي");
        phrase("friend", "صاحبي");
        phrase("you are welcome", "بلا جميل");
        phrase("you are welcome anytime", "بلا جميل، فاي وقت");
        phrase("please", "عفاك");
        phrase("sorry", "سمح ليا");
        phrase("excuse me", "سمح ليا");
        phrase("yes", "إيه");
        phrase("no", "لا");
        phrase("okay", "واخا");
        phrase("ok", "واخا");
        phrase("good luck", "الله يعاون");
        phrase("congratulations", "مبروك");
        phrase("how are you", "كيداير؟");
        phrase("how are you doing", "كيداير؟");
        phrase("i am fine", "أنا بخير");
        phrase("what is your name", "شنو سميتك؟");
        phrase("my name is", "سميتي");
        phrase("my name is sara", "سميتي سارة");
        phrase("where are you from", "منين نتا؟");
        phrase("i am from morocco", "أنا من المغرب");
        phrase("nice to meet you", "متشرفين");
        phrase("see you later", "نشوفك من بعد");
        phrase("catch you later", "نشوفك من بعد");
        phrase("goodbye", "بسلامة");
        phrase("bye", "بسلامة");
        phrase("i love you", "كنحبك");
        phrase("i love morocco", "كنحب المغرب");
        phrase("i love darija", "كنحب الدارجة");
        phrase("i don't understand", "ما فهمتش");
        phrase("do you speak english", "واش كتهضر بالإنجليزية؟");
        phrase("do you speak arabic", "واش كتهضر بالعربية؟");
        phrase("i don't speak arabic", "ما كنهضرش بالعربية");
        phrase("i speak a little darija", "كنهضر شوية د الدارجة");
        phrase("what does this mean", "شنو كتعني هادشي؟");
        phrase("can you help me", "واش تقدر تعاوني؟");
        phrase("can you help me please", "واش تقدر تعاوني، عافاك؟");
        phrase("help", "عاونوني");
        phrase("help me", "عاونوني");
        phrase("stop", "حبس");
        phrase("let's go", "يالاه نمشيو");
        phrase("i am hungry", "أنا جيعان");
        phrase("i am thirsty", "أنا عطشان");
        phrase("i am tired", "أنا عييان");
        phrase("i am happy", "أنا فرحان");
        phrase("i am sad", "أنا حزين");
        phrase("long time no see", "بعيد ما شفتك");
        phrase("take care", "تهلا فراسك");
        phrase("no worries", "ما كاين مشكل");
        phrase("it is up to you", "هادا راجع ليك");
        phrase("i am on my way", "أنا فالطريق");
        phrase("never mind", "ما عليكش");
        phrase("good for you", "مبروك عليك");
        phrase("i cannot wait", "ما نقدرش نصبر");

        // Travel, food and shopping
        phrase("where is the bathroom", "فين الحمام؟");
        phrase("where is the toilet", "فين الحمام؟");
        phrase("where is the train station", "فين محطة القطار؟");
        phrase("where is the airport", "فين المطار؟");
        phrase("where is the hotel", "فين الأوتيل؟");
        phrase("where is the bus stop", "فين محطة الطوبيس؟");
        phrase("where is the station", "فين المحطة؟");
        phrase("how much is this", "بشحال هادشي؟");
        phrase("how much does it cost", "بشحال هادشي؟");
        phrase("that is expensive", "هادشي غالي");
        phrase("it is too expensive", "غالي بزاف");
        phrase("i want a taxi", "بغيت طاكسي");
        phrase("i want to buy a ticket", "بغيت نشري تذكرة");
        phrase("i want to buy a ticket to marrakech", "بغيت نشري تذكرة لمراكش");
        phrase("i want to eat", "بغيت ناكل");
        phrase("i want to drink", "بغيت نشرب");
        phrase("i want water", "بغيت ما");
        phrase("i want tea", "بغيت أتاي");
        phrase("i want coffee", "بغيت قهوة");
        phrase("the bill please", "الحساب عفاك");
        phrase("the check please", "الحساب عفاك");
        phrase("this is delicious", "هادشي بنين");
        phrase("i am vegetarian", "أنا نباتي");
        phrase("i am lost", "أنا تايه");
        phrase("no way", "ما يمكنش");
        phrase("go straight then turn left", "مشي نيشان، من بعد دور لليسار");
        phrase("one", "واحد");
        phrase("two", "جوج");
        phrase("three", "تلاتة");
        phrase("four", "ربعة");
        phrase("five", "خمسة");
        phrase("six", "ستة");
        phrase("seven", "سبعة");
        phrase("eight", "تمنية");
        phrase("nine", "تسعة");
        phrase("ten", "عشرة");

        // Time and useful nouns
        phrase("today", "اليوم");
        phrase("tomorrow", "غدا");
        phrase("yesterday", "البارح");
        phrase("now", "دابا");
        phrase("later", "من بعد");
        phrase("this morning", "هاد الصباح");
        phrase("this evening", "هاد المسا");
        phrase("tonight", "هاد الليل");
        phrase("water", "ما");
        phrase("bread", "خبز");
        phrase("tea", "أتاي");
        phrase("coffee", "قهوة");
        phrase("food", "ماكلة");
        phrase("money", "فلوس");
        phrase("ticket", "تذكرة");
        phrase("train", "قطار");
        phrase("bus", "طوبيس");
        phrase("taxi", "طاكسي");
        phrase("airport", "مطار");
        phrase("hotel", "أوتيل");
        phrase("station", "محطة");
        phrase("market", "سوق");
        phrase("hospital", "مستشفى");
        phrase("pharmacy", "فارماسيان");
        phrase("police", "بوليس");
        phrase("city", "مدينة");
        phrase("country", "بلاد");
        phrase("morocco", "المغرب");
        phrase("marrakech", "مراكش");
        phrase("casablanca", "الدار البيضاء");
        phrase("rabat", "الرباط");
        phrase("fes", "فاس");
        phrase("tangier", "طنجة");
        phrase("agadir", "أكادير");

        // Adjectives
        phrase("beautiful", "زوين");
        phrase("pretty", "زوين");
        phrase("good", "مزيان");
        phrase("bad", "خايب");
        phrase("big", "كبير");
        phrase("small", "صغير");
        phrase("hot", "سخون");
        phrase("cold", "بارد");
        phrase("expensive", "غالي");
        phrase("cheap", "رخيص");
        phrase("fast", "دغيا");
        phrase("slow", "بشوية");
        phrase("easy", "ساهل");
        phrase("difficult", "صعيب");
        phrase("open", "محلول");
        phrase("closed", "مسدود");
        phrase("clean", "نقي");
        phrase("dirty", "موسخ");
        phrase("new", "جديد");
        phrase("old", "قديم");

        // Expressions and idioms: the meaning, not the words
        phrase("break a leg", "الله يعاون");
        phrase("it's raining cats and dogs", "الشتا كتصب");
        phrase("that exam was a piece of cake", "داك الامتحان كان ساهل ماهل");
        phrase("you're pulling my leg", "واش كتضحك عليا؟");
        phrase("stop beating around the bush and tell me the truth", "حبس ضرب حول الحيط وقول ليا الحق");
        phrase("she let the cat out of the bag", "هي فضحت السر");
        phrase("it costs an arm and a leg", "غالي بزاف");
        phrase("we killed two birds with one stone", "بضربة وحدة، قضينا جوج حوايج");
        phrase("speak of the devil", "هضرنا على الجحش، جاك بالسرج");
        phrase("the early bird catches the worm", "اللي بكّر ربح");
        phrase("every cloud has a silver lining", "كل ضيق فيه فرج");
        phrase("better late than never", "اللي جا متأخر خير من ما جا");
        phrase("actions speak louder than words", "الكلام ساهل، الأفعال هي اللي كتبان");
        phrase("once in a blue moon he calls me", "قليل وين كيعيط ليا");
        phrase("i am over the moon about the news", "طاير بالفرح من هاد الخبر");
        phrase("are you serious", "واش نتا جاد؟");

        // Phrasal verbs
        phrase("i need to look after my little brother", "خاصني نهلا فخويا الصغير");
        phrase("can you figure out what is wrong", "واش تقدر تفهم شنو وقع؟");
        phrase("do not give up now", "ما تسلمش دابا");
        phrase("my car broke down on the highway", "الطوموبيل ديالي تعطلات فالطريق السيار");
        phrase("he turned down the job offer", "رفض عرض العمل");
        phrase("we ran out of milk", "سالا الحليب عندنا");
        phrase("i am looking forward to seeing you", "كنتشوق نشوفك");
        phrase("please turn off the light", "عافاك طفي الضو");
        phrase("we get along very well", "متفاهمين بزاف");
        phrase("hold on a second", "تسنى شوية");

        // Informal English, slang and social media
        phrase("hey what is up", "أهلا، شنو كاين؟");
        phrase("i am going to be a bit late", "غادي نتأخر شوية");
        phrase("that is so cool", "هادشي ناضي بزاف");
        phrase("i am broke until payday", "ما عنديش فلوس حتى لليوم اللي كايتخلص فيه");
        phrase("let us hang out this weekend", "يالاه نخرجو هاد الويكاند");
        phrase("chill out everything is fine", "هد راسك، كلشي مزيان");
        phrase("i will text you later", "غادي نصيفط ليك رسالة من بعد");
        phrase("that is none of your business", "هادا ماشي شغلك");
        phrase("give me a break", "سيبك مني");
        phrase("this party is lit", "هاد السهرة ناضية بزاف");
        phrase("he is a real pain in the neck", "هو كيصدع ليا راسي");
        phrase("she is my bestie", "هي صحبتي الغالية");
        phrase("that guy is loaded", "داك الراجل عندو فلوس بزاف");
        phrase("i am dead tired", "أنا ميت بالعياء");
        phrase("this is a rip off", "هادشي نصب");
        phrase("that is awesome bro", "ناضي بزاف يا خويا");
        phrase("i am broke man", "مفلس يا صاحبي");
        phrase("that is sick", "هادشي ناضي بزاف");

        // Questions
        phrase("how much does this cost", "بشحال هادشي؟");
        phrase("what time is it", "شحال فالساعة؟");
        phrase("why didn't you call me", "علاش ما عيطتيش ليا؟");
        phrase("are we still meeting tomorrow", "واش مازال غاديين نتلاقاو غدا؟");
        phrase("how do you say this in darija", "كيفاش كتقول هادشي بالدارجة؟");
        phrase("can you do it", "واش تقدر ديرها؟");

        // Emotions
        phrase("i miss you so much", "توحشتك بزاف");
        phrase("i am so proud of you", "أنا فخور بيك بزاف");
        phrase("i am really sorry for what i said", "سمح ليا بزاف على اللي قلته");
        phrase("i am scared of losing you", "خايف نخسرك");
        phrase("you made my day", "فرحتيني بزاف اليوم");
        phrase("stop yelling you are scaring the children", "حبس الصياح، كتخوف الدراري");

        // Sarcasm and humor (the tone is part of the meaning)
        phrase("oh great another meeting that could have been an email",
                "هايلة! اجتماع آخر كان يقدر يكون غير إيميل");
        phrase("yeah sure i totally believe you", "إيه، واخا، كنصدقك 100%");
        phrase("best day ever", "أحسن نهار فحياتي");
        phrase("i just love waiting two hours", "كنعشق نتسنا ساعتين!");
        phrase("well done you broke it again", "مبروك عليك، خربتيها مرة أخرى");
        phrase("what a surprise", "يا للمفاجأة");

        // Short conversations
        phrase("a are you coming tonight b i cannot i have to work",
                "أ: واش غادي تجي هاد الليل؟ ب: ما نقدرش، خاصني نخدم.");
        phrase("a how much is this b it is 200 dirhams a that is too expensive",
                "أ: بشحال هادشي؟ ب: ميتين درهم. أ: هادشي غالي بزاف.");
        phrase("a where is the station b go straight then turn left",
                "أ: فين المحطة؟ ب: مشي نيشان، من بعد دور لليسار.");
        phrase("a did you eat b not yet i am starving",
                "أ: واش كليتي؟ ب: مازال، أنا كنموت بالجوع.");
        phrase("a thank you so much b you are welcome anytime",
                "أ: شكرا بزاف! ب: بلا جميل، فاي وقت.");
        phrase("a i am sorry i am late b no problem we just started",
                "أ: سمح ليا تعخرت. ب: ما كاين مشكل، غير بدينا.");

        // Small word list, used only by the guarded word-level fallback.
        word("i", "أنا");
        word("me", "أنا");
        word("you", "نتا");
        word("he", "هو");
        word("she", "هي");
        word("we", "حنا");
        word("they", "هوما");
        word("my", "ديالي");
        word("your", "ديالك");
        word("and", "و");
        word("or", "ولا");
        word("but", "ولكن");
        word("with", "مع");
        word("without", "بلا");
        word("in", "في");
        word("on", "على");
        word("from", "من");
        word("for", "ل");
        word("because", "حيت");
        word("very", "بزاف");
        word("what", "شنو");
        word("where", "فين");
        word("when", "إيمتا");
        word("why", "علاش");
        word("who", "شكون");
        word("how", "كيفاش");
        word("want", "بغيت");
        word("need", "محتاج");
        word("have", "عندي");
        word("know", "كنعرف");
        word("understand", "كنفهم");
        word("speak", "كنهضر");
        word("go", "نمشي");
        word("come", "نجي");
        word("eat", "ناكل");
        word("drink", "نشرب");
        word("buy", "نشري");
        word("work", "كنخدم");
        word("study", "كنقرا");
        word("live", "كنسكن");
        word("love", "كنحب");
        word("like", "كيعجبني");
        word("good", "مزيان");
        word("bad", "خايب");
        word("beautiful", "زوين");
        word("big", "كبير");
        word("small", "صغير");
        word("water", "ما");
        word("tea", "أتاي");
        word("coffee", "قهوة");
        word("bread", "خبز");
        word("money", "فلوس");
        word("train", "قطار");
        word("taxi", "طاكسي");
        word("hotel", "أوتيل");
        word("airport", "مطار");
        word("morocco", "المغرب");
        word("marrakech", "مراكش");
        word("casablanca", "الدار البيضاء");
        word("rabat", "الرباط");
        word("fes", "فاس");
        word("tangier", "طنجة");
        word("agadir", "أكادير");
        word("yes", "إيه");
        word("no", "لا");
        word("please", "عفاك");
        word("thanks", "شكرا");
        word("sorry", "سمح ليا");
        word("hello", "السلام عليكم");
        word("goodbye", "بسلامة");
        word("one", "واحد");
        word("two", "جوج");
        word("three", "تلاتة");
        word("four", "ربعة");
        word("five", "خمسة");
        word("happy", "فرحان");
        word("sad", "حزين");
        word("hot", "سخون");
        word("cold", "بارد");
    }

    private static void phrase(String english, String darija) {
        PHRASES.put(phraseKey(english), darija);
    }

    private static void word(String english, String darija) {
        WORDS.put(normalize(english), darija);
    }

    /**
     * Phrase keys ignore punctuation and case and expand contractions, so "Good morning! How are you?" matches the
     * curated sentence while the original punctuation is still restored by withLocalizedPunctuation.
     */
    private static String phraseKey(String value) {
        String withoutPunctuation = PHRASE_SEPARATORS.matcher(normalize(value)).replaceAll(" ");
        return withoutPunctuation.replaceAll("\\s+", " ").trim();
    }

    private static String normalize(String value) {
        String text = value == null ? "" : value.replace('’', '\'').replace('‘', '\'');
        // Lower-case before expanding contractions so "I'm" and "i'm" behave identically.
        text = text.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : CONTRACTIONS.entrySet()) {
            text = text.replace(entry.getKey(), entry.getValue());
        }
        return text.trim().replaceAll("\\s+", " ");
    }

    @Override
    public TranslationResult translate(TranslationCommand command) {
        String text = command.text() == null ? "" : command.text().trim();
        if (text.isEmpty()) {
            return new TranslationResult("", providerName(), modelName(), BASE_NOTICE, false);
        }

        String exact = PHRASES.get(phraseKey(text));
        if (exact != null) {
            return new TranslationResult(withLocalizedPunctuation(exact, text), providerName(), modelName(),
                    BASE_NOTICE, false);
        }

        // Quality-first: only curated phrases are translated. Word-by-word composition produced mixed-script,
        // ungrammatical Darija (e.g. "أنا كيعجبني نشري ticket مراكش"), so an unknown sentence is returned unchanged
        // with an explicit notice instead of a plausible-looking fake translation.
        return new TranslationResult(text, providerName(), modelName(),
                BASE_NOTICE + UNTRANSLATED_NOTICE, false);
    }

    /**
     * Guarded word-level fallback. Returns {@code null} when the sentence is too long or too much of it is unknown,
     * because returning Arabic words in English word order would be a misleading "translation".
     */
    private String wordLevelTranslation(String text) {
        Matcher matcher = TOKEN.matcher(normalize(text));
        List<String> parts = new java.util.ArrayList<>();
        while (matcher.find()) {
            parts.add(matcher.group());
        }
        if (parts.stream().filter(part -> Character.isLetter(part.charAt(0))).count() > MAX_WORD_LEVEL_TOKENS) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        int contentTokens = 0;
        int mappedTokens = 0;
        for (String part : parts) {
            if (!Character.isLetter(part.charAt(0))) {
                out.append(localizePunctuation(part));
                continue;
            }
            if (DROPPED_WORDS.contains(part)) {
                continue;
            }
            contentTokens++;
            String mapped = WORDS.get(part);
            if (mapped != null) {
                mappedTokens++;
            }
            out.append(mapped == null ? part : mapped).append(' ');
        }
        if (contentTokens == 0 || (double) mappedTokens / contentTokens < MIN_COVERAGE) {
            return null;
        }
        return out.toString()
                .replaceAll("\\s+([،؛؟!.,])", "$1")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String withLocalizedPunctuation(String translation, String original) {
        String trimmed = original.trim();
        if (trimmed.endsWith("?")) {
            return translation.replaceAll("[؟?]$", "") + "؟";
        }
        if (trimmed.endsWith("!")) {
            return translation.endsWith("!") ? translation : translation + "!";
        }
        return translation;
    }

    private static String localizePunctuation(String punctuation) {
        return punctuation.replace("?", "؟").replace(",", "،").replace(";", "؛");
    }

    @Override
    public String providerName() {
        return "offline-demo";
    }

    @Override
    public String modelName() {
        return "phrasebook-v2";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }
}
