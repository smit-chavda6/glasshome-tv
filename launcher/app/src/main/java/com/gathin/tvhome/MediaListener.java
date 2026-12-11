package com.gathin.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Home may read the media sessions of other apps (Home settings: Now playing): Android
 * shares them with apps that hold notification access. No notification is read or kept.
 *
 * Grant it once over adb:
 *   cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener
 */
public class MediaListener extends NotificationListenerService {
}
