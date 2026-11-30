package com.endsight.dungeon;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

public final class QuizChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        // -- Oruo's chat, as latest.log has it on 2026-11-09 (colour codes kept) -------
        QuizLogic.Asking asking = new QuizLogic.Asking();
        check(!asking.feed("§4[STATUE] Oruo the Omniscient§r§f: Answer incorrectly, and your moment of ineptitude will live on for generations."),
                "an intro line is not a question");
        check(!asking.feed("§f                                §r§6§lQuestion #1"), "the header alone is not a question");
        check(!asking.feed("§f                    §r§6What is the name of Rick's brother?"), "nor the header and the question");
        check(!asking.feed("    §6 ⓐ §aWendell") && !asking.feed("    §6 ⓑ §aJamie"), "nor two options");
        check(asking.feed("    §6 ⓒ §aPat"), "the third option completes it");
        check(asking.index() == 1 && "What is the name of Rick's brother?".equals(asking.text()), "number and question read");
        check(asking.options().equals(List.of("Wendell", "Jamie", "Pat")), "options read without their letters");
        check(!asking.feed("    §6 ⓐ §aWendell"), "a stray option after the question is ignored");
        asking.feed("§f                                §r§6§lQuestion #2");
        asking.feed("§f                   §r§6How many total Fairy Souls are there?");
        asking.feed("    §6 ⓐ §a289 Fairy Souls");
        asking.feed("    §6 ⓑ §a247 Fairy Souls");
        check(asking.feed("    §6 ⓒ §a253 Fairy Souls") && asking.index() == 2
                && asking.options().get(0).equals("289 Fairy Souls"), "the next question replaces the last");

        // -- the labels over the answer blocks ("ⓑ Year 525." in the clip) -------------
        check(QuizLogic.lettered("ⓑ Year 525.") && "Year 525".equals(QuizLogic.option("ⓑ Year 525.")),
                "a label loses its letter and full stop");
        check("289 Fairy Souls".equals(QuizLogic.option("§6ⓐ §a289 Fairy Souls.")), "colour codes on a label are ignored");
        check(!QuizLogic.lettered("Question #3") && !QuizLogic.lettered("Oruo the Omniscient"), "other names are not options");
        check("Storm".equals(QuizLogic.option("C Storm")), "an old book's lettered answer still reads bare");
        check("Pat".equals(QuizLogic.option("Ⓒ Pat.")) && QuizLogic.lettered("Ⓒ Pat."),"uppercase circled options");
        check("Kat".equals(QuizLogic.option("[B] Kat")) && QuizLogic.lettered("[B] Kat"),"bracketed options");
        check("Jamie".equals(QuizLogic.option("A) Jamie")) && QuizLogic.lettered("A) Jamie"),"punctuated options");
        asking.feed("Question #3");asking.feed("What is the status of Maxor, Storm,");asking.feed("Goldor, and Necron?");
        asking.feed("Ⓐ Professor");asking.feed("[B] The Wither Lords");
        check(asking.feed("C) Necromancer Lord") && asking.text().equals("What is the status of Maxor, Storm, Goldor, and Necron?"),"wrapped question and mixed option markers");

        // -- verdicts, and whose they are ----------------------------------------------
        check(QuizLogic.ruling("§4[STATUE] Oruo the Omniscient§r§f: §r§dImFear §r§aanswered §r§6Question #1 §r§acorrectly!")
                .equals(new QuizLogic.Ruling(QuizLogic.Verdict.RIGHT, "ImFear")), "a right answer, and who gave it");
        check(QuizLogic.ruling("[STATUE] Oruo the Omniscient: ImFear answered the final question correctly!")
                .equals(new QuizLogic.Ruling(QuizLogic.Verdict.RIGHT, "ImFear")), "the final answer is a right answer too");
        check(QuizLogic.ruling("[STATUE] Oruo the Omniscient: ImFear chose the wrong answer! I shall never forget this moment of misrememberance.")
                .equals(new QuizLogic.Ruling(QuizLogic.Verdict.WRONG, "ImFear")), "a wrong answer");
        check(QuizLogic.ruling("[STATUE] Oruo the Omniscient: Teammate_1 answered Question #2 correctly!")
                .equals(new QuizLogic.Ruling(QuizLogic.Verdict.RIGHT, "Teammate_1")), "a teammate's answer names them");
        check(QuizLogic.ruling("§aQuiz has reset. You can try again!").verdict() == QuizLogic.Verdict.RESET, "the room resets");
        check(QuizLogic.ruling("[STATUE] Oruo the Omniscient: I bestow upon you all the power of a hundred years!").verdict()
                == QuizLogic.Verdict.DONE, "the room is done");
        check(QuizLogic.ruling("[STATUE] Oruo the Omniscient: Yikes") == null
                && QuizLogic.ruling("[STATUE] Oruo the Omniscient: One more question!") == null
                && QuizLogic.ruling("[STATUE] Oruo the Omniscient: 2 questions left... Then you will have proven your worth to me!") == null,
                "chatter says nothing");
        check(QuizLogic.ruling("[VIP+] Someone: ImFear answered Question #1 correctly!") == null, "a player typing it is not Oruo");
        check(QuizLogic.oruo("§4[STATUE] Oruo the Omniscient§r§f: I am Oruo"), "Oruo speaking is the room");

        // -- which block a teammate answered at ---------------------------------------
        check(QuizLogic.standingAt(List.of(7.5, 1.8, 9.0), 5, 2) == 1, "beside one block, far from the others");
        check(QuizLogic.standingAt(List.of(6.0, 7.0, 9.0), 5, 2) == -1, "out of reach of every block");
        check(QuizLogic.standingAt(List.of(3.5, 4.5, 9.0), 5, 2) == -1, "between two blocks says nothing");
        check(QuizLogic.standingAt(List.of(), 5, 2) == -1, "no labels, no answer");

        // -- the year is worked out, and matched what the server took ------------------
        check(QuizLogic.skyblockYear(Instant.parse("2026-11-09T10:06:40Z").toEpochMilli()) == 525, "year 525 on the night");
        check(QuizLogic.skyblockYear(Instant.parse("2019-06-11T17:56:00Z").toEpochMilli()) == 1, "year 1 at the start");
        check("Year 525".equals(QuizLogic.worked("What SkyBlock year is it?", Instant.parse("2026-11-09T10:06:40Z").toEpochMilli())),
                "the year question is answered from the clock");
        check(QuizLogic.worked("What is the name of Rick's brother?", 0) == null, "other questions are not worked out");

        // -- the bundled book ---------------------------------------------------------
        QuizLogic.Book bundled = new QuizLogic.Book();
        Path file = Files.createTempDirectory("endsight-quiz").resolve("quiz-answers.txt");
        bundled.load(file);
        check("289 Fairy Souls".equals(bundled.deduce("How many total Fairy Souls are there?",
                List.of("289 Fairy Souls", "247 Fairy Souls", "253 Fairy Souls"))), "the server's own count");
        check("Necromancer Lord".equals(bundled.deduce("What is the status of Sadan?",
                List.of("Professor", "The Wither Lords", "Necromancer Lord"))), "a lore answer");
        check("Kat".equals(bundled.deduce("What is the name of the person that upgrades pets?", List.of("Jamie", "Kat", "Elle"))),
                "another accepted answer");
        check("Zombie Spider".equals(bundled.deduce("Which of these enemies does not spawn in the Spider's Den?",
                List.of("Zombie Spider", "Voracious Spider", "Splitter Spider"))),
                "the full answer pool covers another outsider variant");
        // Either of two answers, whichever the room shows.
        check("Wither Skeleton".equals(bundled.deduce("Which of these enemies does not spawn in the Spider's Den?",
                List.of("Wither Skeleton", "Voracious Spider", "Splitter Spider"))), "first of two answers when shown");
        check("Night Spider".equals(bundled.deduce("Which of these enemies does not spawn in the Spider's Den?",
                List.of("Night Spider", "Dasher Spider", "Splitter Spider"))), "second of two answers when shown");
        // The answers learned in play on 2026-11-10, now in every install, letters taken off.
        check("The Blood Room".equals(bundled.deduce("Which room hides the Wither Lords' portal?",
                List.of("The Entrance", "The Blood Room", "The Fairy Room"))), "a learned answer ships bundled");
        check("2".equals(bundled.deduce("How much score does a death cost?", List.of("2", "5", "10"))), "a bare number answer");
        check("A chest".equals(bundled.deduce("What does the Mimic pretend to be?", List.of("A zombie", "A chest", "A sign"))),
                "an answer that itself starts with A");
        check(bundled.answer("What SkyBlock year is it?") == null, "the year is never stored");

        // -- learning ------------------------------------------------------------------
        QuizLogic.Book book = new QuizLogic.Book();
        String a = "Which Wither Lord is crushed under pillars?";
        check(!book.knows(a), "an unseen question is unknown");
        check(book.learn(a, "Goldor"), "learning a new answer reports a change");
        check(!book.learn(a, "Goldor"), "learning the same answer again reports no change");
        check("Goldor".equals(book.answer("which wither lord is crushed under pillars!")), "found again despite punctuation");
        check(book.learn(a, "Maxor") && "Maxor".equals(book.answer(a)), "a corrected answer overwrites the old one");
        check(!book.learn(a, "  "), "a blank answer is not learned");

        book.load(file);
        book.learn("How many total Fairy Souls are there?", "289 Fairy Souls");
        book.learn("What is the colour of the sky?", "Blue");
        book.save();
        check(Files.readAllLines(file).size() == 3, "only the new answer is written; a confirmed bundled one is not");
        QuizLogic.Book reopened = new QuizLogic.Book();
        reopened.load(file);
        check("Blue".equals(reopened.answer("What is the colour of the sky")), "an answer survives the round trip");

        Files.write(file, List.of("# a comment", "", "malformed line with no separator", "= dangling",
                "trailing = Storm ", "what is the status of sadan = Shaman Necromancer"));
        reopened.load(file);
        check("Storm".equals(reopened.answer("trailing")), "surrounding whitespace is trimmed, junk skipped");
        check("Shaman Necromancer".equals(reopened.answer("What is the status of Sadan?")), "a local answer beats the bundled one");

        QuizLogic.Book stale = new QuizLogic.Book();
        Path staleFile = Files.createTempDirectory("endsight-quiz-stale").resolve("quiz-answers.txt");
        stale.load(staleFile);
        check(stale.exclude("What is the name of Rick's brother?", "Pat"), "a wrong bundled answer is rejected");
        check(stale.answer("What is the name of Rick's brother?") == null, "and stops being given");
        stale.save();
        QuizLogic.Book rememberedWrong = new QuizLogic.Book();
        rememberedWrong.load(staleFile);
        check(rememberedWrong.answer("What is the name of Rick's brother?") == null, "even after a reload");

        // -- elimination ----------------------------------------------------------------
        QuizLogic.Book e = new QuizLogic.Book();
        List<String> opts = List.of("Wendell", "Jamie", "Pat");
        String q = "Who is the youngest?";
        check(e.deduce(q, opts) == null, "no answer and no exclusions means no guess");
        check(e.exclude(q, "Wendell") && !e.exclude(q, "Wendell"), "a wrong answer is news once");
        check(e.deduce(q, opts) == null, "two options left is still a guess, so stay quiet");
        e.exclude(q, "Jamie");
        check("Pat".equals(e.deduce(q, opts)), "one option left is the answer by elimination");
        check(e.answer(q) == null, "elimination does not pretend the answer was taught");
        java.nio.file.Path f2 = Files.createTempDirectory("endsight-quiz2").resolve("book.txt");
        e.load(f2);
        e.exclude(q, "Wendell");
        e.exclude(q, "Jamie");
        e.learn("Settled?", "Kat");
        e.save();
        QuizLogic.Book k2 = new QuizLogic.Book();
        k2.load(f2);
        check(k2.excluded(q).size() == 2 && "Kat".equals(k2.answer("Settled?")), "exclusions and answers come back from the file");
        check(!Files.readString(f2).contains("settled? !="), "a solved question writes no exclusion line");

        QuizLogic.Book variants=new QuizLogic.Book();variants.load(Files.createTempDirectory("quiz-variants").resolve("book.txt"));
        String dragon="Which of these is not a dragon in the End?";
        variants.learn(dragon,"Stable Dragon");
        check("Stable Dragon".equals(variants.deduce(dragon,List.of("Wise Dragon","Stable Dragon","Strong Dragon"))),"local confirmed variant wins");
        check("Weak Dragon".equals(variants.deduce(dragon,List.of("Wise Dragon","Weak Dragon","Strong Dragon"))),"bundled variant works when a learned alternative is absent");
        QuizLogic.Book alternatives=new QuizLogic.Book();alternatives.load(null);
        check(alternatives.deduce(dragon,List.of("Weak Dragon","Stable Dragon","Strong Dragon"))==null,"two known alternatives are ambiguous");
        check("Ghast".equals(alternatives.deduce("Which of these monsters only spawns at night?",List.of("Ghast","Zombie","Spider"))),"night question supports the observed Ghast variant");
        check("Zombie Villager".equals(alternatives.deduce("Which of these monsters only spawns at night?",List.of("Zombie Villager","Zombie","Spider"))),"night question retains Zombie Villager variant");
        check("12 Fairy Souls".equals(alternatives.deduce("How many Fairy Souls are there in the End?",List.of("10 Fairy Souls","12 Fairy Souls","15 Fairy Souls"))),"End count preserves the observed answer");
        check("61 Minions".equals(alternatives.deduce("How many unique minions are there?",List.of("60 Minions","61 Minions","62 Minions"))),"confirmed minion count bundled");
        check("Pat".equals(QuizLogic.resolve("pat",List.of("Jamie","Pat","Rick"))),"option spelling is normalized");
        alternatives.exclude(dragon,"Weak Dragon");
        check(alternatives.deduce(dragon,List.of("Weak Dragon","Wise Dragon","Strong Dragon"))==null,"excluded bundled alternative cannot return");
        check("Cave Spider".equals(alternatives.deduce("Which of these enemies does not spawn in the Spider's Den?",List.of("Cave Spider","Voracious Spider","Splitter Spider"))),"full outsider pool");
        check("Dashing Spooder".equals(alternatives.deduce("Which of these enemies does not spawn in the Spider's Den?",List.of("Dashing Spooder","Voracious Spider","Splitter Spider"))),"unusual outsider spelling retained");
        check("12".equals(alternatives.deduce("How many Fairy Souls does the End have?",List.of("10","12","15"))),"short numeric options and alternate wording");
        check("7 Fairy Souls".equals(alternatives.deduce("How many Fairy Souls can be found in the Dungeon Hub?",List.of("7 Fairy Souls","80 Fairy Souls","12 Fairy Souls"))),"Dungeon Hub wins over Hub");
        check("Wool Weaver".equals(alternatives.deduce("Which vendor in the Hub sells stained glass?",List.of("Wool Weaver","Kat","Jamie"))),"vendor wording variant");
        check("Kat".equals(alternatives.deduce("Who upgrades your pets?",List.of("Wool Weaver","Kat","Jamie"))),"pet wording variant");
        check("61".equals(alternatives.deduce("How many unique minions are there?",List.of("60","61","62"))),"numeric minion options");
        check(!alternatives.byElimination("Who upgrades your pets?",List.of("Wool Weaver","Kat","Jamie")),"a family answer is not called elimination");
        check(k2.byElimination(q,opts),"two wrong rulings identify an elimination answer");
        check(alternatives.deduce("Which enemy does not spawn in the dungeon?",List.of("Zombie Spider","Wither Skeleton","Cave Spider"))==null,"outsider rule does not leak into other locations");
        for(String outsider:List.of("Cave Spider","Dashing Spooder","Wither Skeleton","Broodfather","Night Spider","Zombie Spider","Flame Spider","Lonely Spider","Crypt Lurker"))
            check(outsider.equals(alternatives.deduce("Which of these enemies does not spawn in the Spider's Den?",List.of(outsider,"Voracious Spider","Splitter Spider"))),"outsider coverage: "+outsider);
        System.out.println(checks + " quiz checks passed");
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
        checks++;
    }
}
