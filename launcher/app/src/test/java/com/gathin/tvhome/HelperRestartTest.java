package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** After an update the Home helper starts again from the app's new file: only a plain app path is taken. */
public class HelperRestartTest {
    @Test
    public void onlyAPlainAppPathIsTaken() {
        assertEquals("/data/app/~~Ab3_x==/com.gathin.tvhome-Zq9=/base.apk",
                ShellMain.newPath("package:/data/app/~~Ab3_x==/com.gathin.tvhome-Zq9=/base.apk"));
        assertNull(ShellMain.newPath("package:/data/app/x/base.apk; rm -rf /"));
        assertNull(ShellMain.newPath("package:/data/app/../../system/x.apk"));
        assertNull(ShellMain.newPath("package:/sdcard/evil.apk"));
        assertNull(ShellMain.newPath("Error: no package"));
        assertNull(ShellMain.newPath(null));
    }
}
