package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * A personal build writes its person down on the TV (profiles, teams, place, photos), so the public build that
 * updates it later finds the same TV; the public build writes nothing of its own.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class PersonKeptTest {

    @Test
    public void aPersonalBuildKeepsItsPersonOnTheTv() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        Person.load(c);
        SharedPreferences person = c.getSharedPreferences(Person.FILE, Context.MODE_PRIVATE);
        SharedPreferences global = c.getSharedPreferences(Profiles.GLOBAL, Context.MODE_PRIVATE);
        if (!Person.personal()) {
            assertFalse("the public build has no one to keep", person.contains("teams"));
            assertEquals("", global.getString("profiles", ""));
            return;
        }
        assertTrue(person.contains("teams"));
        assertTrue(person.contains("weather_unit"));
        String kept = global.getString("profiles", "");
        assertEquals(Profiles.encode(Profiles.decode("")), kept);
        // What a public build reads back from that list: the same people, not its own "Me".
        assertEquals(Profiles.ALL.length, Profiles.decode(kept).size());
        assertEquals(Profiles.ALL[0][1], Profiles.decode(kept).get(0)[1]);
        // Values already on the TV win over the build's (a later personal build never resets them).
        person.edit().putString("weather_unit", "celsius").apply();
        Person.load(c);
        assertEquals("celsius", Person.weatherUnit);
        // The photos are copied once, as files the public build can show.
        Person.keepFaces(c);
        for (String name : Profiles.PICTURES) assertTrue(name, Person.face(c, name) != null);
        assertEquals(Profiles.PICTURES.length, Person.keptFaces.length);
    }
}
