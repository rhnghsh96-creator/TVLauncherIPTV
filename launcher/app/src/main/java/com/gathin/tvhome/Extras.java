package com.gathin.tvhome;

import android.content.SharedPreferences;

/**
 * The optional extras, each with its own switch on the Control Center's Settings page. The bolder ones
 * start switched off.
 */
final class Extras {

    /** {setting key, name, what it does, "1" if on by default, the group it is listed under in Settings}. */
    static final String[][] ALL = {
            {"x_tonight", "Tonight button", "From 6 PM, a button on the home screen with one thing to watch", "0", "home"},
            {"x_vpn", "VPN button", "In the Control Center: whether a VPN is on, and the way to Surfshark or NordVPN", "1", "home"},
            {"x_search", "Search button", "Search films and series from the home screen; a result opens its page in Encore", "1", "home"},
            {"x_finals", "Final scores", "Under the clock: how your teams' games ended, for 18 hours after", "1", "home"},
            {"x_flip", "Flip between live games", "Watching a game, Up and Down go to other live games; OK lists its channels", "1", "watch"},
            {"x_newweek", "New This Week", "A Stage row of what your provider added in the last 7 days, less what you've seen", "1", "watch"},
            {"x_autotune", "Tune to tracked games", "When a game you chose with Track starts and nothing plays, switches to it after 10 seconds", "1", "watch"},
            {"x_playeralerts", "Score notes while watching", "A short note at the top when a tracked game scores while you watch", "0", "watch"},
            {"x_nightcheck", "Check favourites overnight", "While the TV sleeps, tries a few favourite channels; ones failing two nights go last", "1", "watch"},
            {"x_episodes", "New-episode alerts", "Tells you when a series you liked or saved has new episodes", "1", "watch"},
            {"x_moods", "Mood buttons", "Five picks for a mood, in their own section on Encore", "1", "watch"},
            {"x_family", "Family night list", "A list rated for all ages, in the genres you like", "1", "watch"},
            {"x_similar", "More like this", "A button on each title's page for titles like it", "1", "watch"},
            {"x_people", "Follow people", "Cast on the title page; follow a name to see their titles", "1", "watch"},
            {"x_unfinished", "Pick-up reminders", "Reminds you once of a series you started two weeks ago", "1", "watch"},
            {"x_menu", "Quick menu", "Hold OK on an app: open, move, stop, clear its data, uninstall", "1", "home"},
            {"x_cover", "Instant Home cover", "Shows this screen at once after Home, even after a restart", "1", "home"},
            {"x_taste", "Your taste", "A section of the You page: what you like, with a Surprise me button", "1", "yours"},
            {"x_year", "Your year", "A section of the You page: your year in numbers, what you watched and when", "1", "yours"},
            {"x_share", "Share watchlist", "A code on screen that a phone reads; import a friend's list", "1", "yours"},
            {"x_holidays", "Holiday touch", "On holidays, Stage opens with a little colour and a greeting", "1", "look"},
            {"x_season", "Seasonal dress", "A little snow in winter, a few leaves in autumn", "0", "look"},
            {"x_music", "Music on Home", "While music plays, Home shows the song and its cover", "1", "home"},
            {"x_morning", "Morning screen", "Waking before 10 AM opens Prelude", "0", "home"},
            {"x_tick", "Navigation sound", "A soft tick as the selector moves", "1", "look"},
    };

    static final String[] THEMES = {"Blue", "Warm", "Cool", "Mono"};
    private static final int[] THEME_COLORS = {Ui.BLUE, Ui.ORANGE, Ui.TEAL, 0xFFD5D9E0};

    private Extras() {
    }

    static boolean on(SharedPreferences p, String key) {
        for (String[] x : ALL) if (x[0].equals(key)) return p.getBoolean(key, "1".equals(x[3]));
        return false;
    }

    static int theme(SharedPreferences p) {
        return Math.max(0, Math.min(THEMES.length - 1, p.getInt("x_theme", 0)));
    }

    /** The colour of focus light everywhere, from the chosen theme. */
    static int themeColor(SharedPreferences p) {
        return THEME_COLORS[theme(p)];
    }
}
