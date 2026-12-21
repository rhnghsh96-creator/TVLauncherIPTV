package com.gathin.tvhome;

/**
 * Exists only so Android lets this app see which app is playing music (MediaSessionManager.getActiveSessions needs
 * an enabled notification listener). It reads no notifications. Switched on once from a computer:
 *   adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener
 * and off again with disallow_listener.
 */
public class MediaListener extends android.service.notification.NotificationListenerService {
    @Override
    public void onListenerConnected() {
        NowPlaying.get(this).refresh();
    }
}
