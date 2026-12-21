package com.gathin.tvhome;

import android.app.Application;

/** Runs before any screen, service or receiver of the app: reads this build's starting choices (Person). */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Reports.start(this);                  // crash and freeze reports, kept on the TV, account scrubbed out
        Person.load(this);
        NightCheck.schedule(this);            // the overnight check of favourite channels (3–5 am, when quiet)
        LayoutAudit.startIfAsked(this);       // testing only: off unless switched on over adb
    }
}
