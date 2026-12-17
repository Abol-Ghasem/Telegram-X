/*
 * This file is a part of Telegram X
 * Copyright © 2014 (tgx-android@pm.me)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * File created on 17/12/2026
 */
package org.thunderdog.challegram.config;

import androidx.annotation.AnyThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;

import org.thunderdog.challegram.loader.AvatarReceiver;
import org.thunderdog.challegram.loader.ImageLoader;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.widget.AvatarView;
import org.thunderdog.challegram.unsorted.Settings;

import me.vkryl.core.BitwiseUtils;

/**
 * Emergency Mode: a set of kill-switches that are checked in hot paths.
 * <p>
 * Every switch is persisted through {@link Settings} as an ordinary boolean,
 * but is read exclusively from cached static flags, so checking a switch never touches the database.
 * Cached flags are restored by {@link Settings} once its database is opened
 * and stay in sync with the persisted values for the rest of the process lifetime.
 * <p>
 * To add a switch: add its key to {@link Settings} and to {@link #KEYS}, then expose
 * a dedicated {@code isXxx()} method like {@link #isProfilePhotosDisabled()}.
 */
public final class EmergencyMode {
  /**
   * Settings keys of all switches. The index of a key is its bit in {@link #flags},
   * so the order of this array must never change: append new keys to the end.
   */
  private static final String[] KEYS = {
    Settings.KEY_EMERGENCY_MODE_DISABLE_PROFILE_PHOTOS
  };

  private static final int INDEX_DISABLE_PROFILE_PHOTOS = 0;

  /** Cached state of every switch, one bit per index of {@link #KEYS}. */
  private static volatile int flags;

  private EmergencyMode () { }

  // Switches

  /** Profile photos of users, bots, groups and channels are neither requested nor displayed. */
  @AnyThread
  public static boolean isProfilePhotosDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_PROFILE_PHOTOS);
  }

  @AnyThread
  public static boolean isEnabled (@NonNull String settingsKey) {
    final int index = indexOfKey(settingsKey);
    return index != -1 && BitwiseUtils.hasFlag(flags, 1 << index);
  }

  @AnyThread
  public static void setEnabled (@NonNull String settingsKey, boolean enabled) {
    final int index = indexOfKey(settingsKey);
    if (index == -1) {
      throw new IllegalArgumentException(settingsKey);
    }
    final int flag = 1 << index;
    if (BitwiseUtils.hasFlag(flags, flag) == enabled) {
      return;
    }
    // Update the cached value first, so every thread sees the new state immediately
    flags = BitwiseUtils.setFlag(flags, flag, enabled);
    Settings.instance().putBoolean(settingsKey, enabled);
    if (UI.inUiThread()) {
      apply();
    } else {
      UI.post(EmergencyMode::apply);
    }
  }

  private static int indexOfKey (@Nullable String settingsKey) {
    if (settingsKey != null) {
      for (int i = 0; i < KEYS.length; i++) {
        if (KEYS[i].equals(settingsKey)) {
          return i;
        }
      }
    }
    return -1;
  }

  /**
   * Restores the cached state from the database.
   * Called by {@link Settings} right after its database is opened,
   * so it deliberately uses the passed instance instead of {@link Settings#instance()}.
   */
  public static void restore (@NonNull Settings settings) {
    int flags = 0;
    for (int i = 0; i < KEYS.length; i++) {
      if (settings.getBoolean(KEYS[i], false)) {
        flags |= 1 << i;
      }
    }
    EmergencyMode.flags = flags;
  }

  // Applying changes without a restart

  @UiThread
  private static void apply () {
    // Releases avatar receivers (which cancels queued & in-flight avatar downloads)
    // and requests their contents again, so the switch works without a restart.
    AvatarReceiver.invalidateAll();
    AvatarView.invalidateAll();
    if (isProfilePhotosDisabled()) {
      // Cancels avatars requested by anything that does not hold an AvatarReceiver
      ImageLoader.instance().cancelAvatarDownloads();
    }
  }
}
