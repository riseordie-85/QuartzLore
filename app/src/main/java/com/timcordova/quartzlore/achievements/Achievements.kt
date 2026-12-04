package com.timcordova.quartzlore.achievements

/**
 * The 56 achievements from docs/achievements.md. [progress] and [goal] give the "3 / 5" shown on
 * achievements that count toward a number; [check] decides the rest.
 */
class Achievement(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val goal: Int = 0,
    val progress: ((Stats) -> Int)? = null,
    private val rule: ((Stats) -> Boolean)? = null,
) {
    fun unlocked(s: Stats): Boolean = rule?.invoke(s) ?: ((progress?.invoke(s) ?: 0) >= goal)
}

object Achievements {
    private const val HOUR = 3_600_000L
    private const val MINUTE = 60_000L

    private const val BOOKS = "Book & Series Milestones"
    private const val SPEED = "Listening Speed & Pacing"
    private const val HABITS = "Streaks & Habits"
    private const val DISCOVERY = "Narrator & Discovery"
    private const val CHEEKY = "Cheeky & LitRPG-Inspired"
    private const val QUIRKS = "Playback & Listener Quirks"
    private const val HUMOR = "Speed & Binge Humor"
    private const val REACTIONS = "Book & Story Reactions"
    private const val SNARK = "LitRPG / System AI Snark"

    private fun finished(id: String, title: String, text: String, n: Int) =
        Achievement(id, title, text, BOOKS, n, { it.finishes.size })

    private fun streak(id: String, title: String, n: Int, category: String = HABITS) =
        Achievement(id, title, "Hit a $n-day listening streak", category, n, { it.longestStreak })

    val all: List<Achievement> = listOf(
        // Book & Series Milestones
        finished("cover_to_cover", "Cover to Cover", "Finish your first audiobook", 1),
        finished("page_turner", "Page Turner", "Finish 5 audiobooks", 5),
        finished("shelf_clearer", "Shelf Clearer", "Finish 25 audiobooks", 25),
        finished("library_card", "Library Card Maxed", "Finish 50 audiobooks", 50),
        finished("centurion", "Centurion Listener", "Finish 100 audiobooks", 100),
        Achievement("rabbit_hole", "Down the Rabbit Hole", "Start a book in a series", BOOKS, rule = { it.startedSeries }),
        Achievement("binge_listener", "Binge Listener", "Finish 3 books in the same series back-to-back", BOOKS, rule = { it.bingeSeries }),
        Achievement("series_slayer", "Series Slayer", "Complete an entire multi-book series", BOOKS, rule = { it.seriesCompleted }),
        Achievement("tome_conqueror", "Tome Conqueror", "Finish a book over 20 hours long", BOOKS, rule = { it.finishedLongerThan(20) }),
        Achievement("doorstopper", "Doorstopper", "Finish a book over 35 hours long", BOOKS, rule = { it.finishedLongerThan(35) }),
        Achievement("novella_nibble", "Novella Nibble", "Finish a book under 3 hours in one day", BOOKS, rule = { it.novellaInADay }),

        // Listening Speed & Pacing
        Achievement("purist", "1.0x Purist", "Finish an entire book at normal 1.0x speed", SPEED, rule = { s -> s.finishedAllAt { it in 0.99f..1.01f } }),
        Achievement("speed_demon", "Speed Demon", "Finish a book at 1.5x speed or higher", SPEED, rule = { s -> s.finishedAllAt { it >= 1.499f } }),
        Achievement("chipmunk", "Chipmunk Mode", "Listen at 2.0x speed or higher for an hour", SPEED, 60, { (it.msAtSpeed(2f) / MINUTE).toInt() }),
        Achievement("ludicrous", "Ludicrous Speed", "Finish a chapter at 2.5x+ speed", SPEED, rule = { it.chapterAtSpeed }),
        Achievement("marathon", "Marathon Session", "Listen for 4+ hours in a single day", SPEED, rule = { it.maxDayMs >= 4 * HOUR }),
        Achievement("unstoppable", "Unstoppable", "Listen for 8+ hours in a single day", SPEED, rule = { it.maxDayMs >= 8 * HOUR }),

        // Streaks & Habits
        streak("daily_dose", "Daily Dose", 7),
        streak("habit_formed", "Habit Formed", 30),
        streak("dedicated", "Dedicated Listener", 100),
        streak("year_of_audio", "Year of Audio", 365),
        Achievement("weekend_warrior", "Weekend Warrior", "Listen for 5+ hours across Saturday and Sunday", HABITS, rule = { it.maxWeekendMs >= 5 * HOUR }),
        Achievement("morning_commuter", "Morning Commuter", "Listen before 8:00 AM five days in a row", HABITS, 5, { it.earlyMorningRun }),
        Achievement("night_owl", "Night Owl", "Listen between 12:00 AM and 4:00 AM", HABITS, rule = { it.anyWindow(0, 4, 5 * MINUTE) }),
        Achievement("lunch_break", "Lunch Break Escape", "Listen between 12:00 PM and 1:00 PM", HABITS, rule = { it.anyWindow(12, 13, 5 * MINUTE) }),

        // Narrator & Discovery
        Achievement("voice_fanatic", "Voice Fanatic", "Finish 3 books narrated by the same voice actor", DISCOVERY, 3, { it.narratorMax }),
        Achievement("full_cast", "Full Cast Experience", "Finish a dramatized or multi-narrator audiobook", DISCOVERY, rule = { it.fullCast }),
        Achievement("genre_hopper", "Genre Hopper", "Finish books in 3 different genres", DISCOVERY, 3, { it.genresFinished.size }),
        Achievement("mood_reader", "Mood Reader", "Have 3 different audiobooks in progress at the same time", DISCOVERY, 3, { it.inProgressNow }),
        Achievement("backlog_buster", "Backlog Buster", "Finish a book that sat in your library for over 6 months", DISCOVERY, rule = { it.backlogBuster }),
        Achievement("instant_gratification", "Instant Gratification", "Start and finish a book within 48 hours of adding it", DISCOVERY, rule = { it.instantGratification }),

        // Cheeky & LitRPG-Inspired
        Achievement("new_achievement", "NEW ACHIEVEMENT!", "Unlock your very first milestone in the app", CHEEKY, rule = { it.unlockedCount >= 1 }),
        Achievement("glurp", "Glurp, Glurp!", "Rewind three times in a row because you zoned out", CHEEKY, rule = { it.glurp }),
        Achievement("side_quest", "Side Quest Complete", "Finish a short story or prequel novella", CHEEKY, rule = { it.sideQuest }),

        // Playback & Listener Quirks
        Achievement("fell_asleep", "Fell Asleep Again", "Rewound over 15 minutes of audio", QUIRKS, rule = { it.bigRewind }),
        Achievement("sleep_roulette", "Sleep Timer Roulette", "Extended the sleep timer 3 times in one night", QUIRKS, rule = { it.sleepRoulette }),
        Achievement("no_time_to_breathe", "No Time to Breathe", "Skipped all intro and outro credits", QUIRKS, rule = { it.skippedCredits }),
        Achievement("commitment_issues", "Commitment Issues", "Started 5 different books without finishing one", QUIRKS, rule = { it.commitmentIssues }),
        Achievement("serial_abandoner", "Serial Abandoner", "Stopped a book at less than 10% progress", QUIRKS, rule = { it.serialAbandoner }),
        Achievement("sunk_cost", "Sunk Cost Fallacy", "Finished a book you paused for over a month", QUIRKS, rule = { it.sunkCost }),
        Achievement("pause_champion", "Pause Champion", "Paused playback 20+ times in a single chapter", QUIRKS, rule = { it.pauseChampion }),

        // Speed & Binge Humor
        Achievement("auctioneer", "Auctioneer Training", "Listened at 2.25x+ speed for 30 minutes", HUMOR, 30, { (it.msAtSpeed(2.25f) / MINUTE).toInt() }),
        Achievement("who_needs_sleep", "Who Needs Sleep?", "Finished a book between 2:00 AM and 5:00 AM", HUMOR, rule = { it.whoNeedsSleep }),
        Achievement("traffic_therapy", "Traffic Therapy", "Listened for 2+ hours during rush hour", HUMOR, rule = { it.maxRushHourMs >= 2 * HOUR }),
        Achievement("liar", "One More Chapter (Liar)", "Kept listening 45 minutes past your sleep timer", HUMOR, rule = { it.pastSleepTimer }),
        Achievement("touch_grass", "Touch Grass", "Listened for 10+ hours in a single weekend", HUMOR, rule = { it.maxWeekendMs >= 10 * HOUR }),

        // Book & Story Reactions
        Achievement("book_hangover", "Book Hangover", "Didn't start a new book for 3+ days after finishing one", REACTIONS, rule = { it.bookHangover }),
        Achievement("plot_twist", "Plot Twist Whiplash", "Rewound right at the final chapter", REACTIONS, rule = { it.plotTwist }),
        Achievement("i_knew_it", "I Knew It!", "Placed a bookmark right before the final chapter", REACTIONS, rule = { it.iKnewIt }),
        Achievement("here_for_the_lore", "Just Here for the Lore", "Finished a book over 30 hours long", REACTIONS, rule = { it.finishedLongerThan(30) }),
        Achievement("book_dragon", "Certified Book Dragon", "Hoarded 25+ unlistened books in your library", REACTIONS, 25, { it.unstartedNow }),
        Achievement("read_the_manual", "Actually Read the Manual", "Listened to the author's note or acknowledgments", REACTIONS, rule = { it.readTheManual }),

        // LitRPG / System AI Snark
        streak("go_outside", "System Notice: Go Outside", 14, SNARK),
        Achievement("plus_one_nerd", "Stat Boost: +1 Nerd", "Finished 10 Sci-Fi or Fantasy audiobooks", SNARK, 10, { it.sciFiFantasyFinished }),
        Achievement("loot_box", "Loot Box: Empty", "Unlocked 10 achievements", SNARK, 10, { it.unlockedCount }),
        Achievement("bare_minimum", "Bare Minimum Achieved", "Kept a streak alive with under 2 minutes of listening", SNARK, rule = { it.bareMinimum }),
    )

    val categories: List<String> = all.map { it.category }.distinct()

    fun byId(id: String) = all.firstOrNull { it.id == id }
}
