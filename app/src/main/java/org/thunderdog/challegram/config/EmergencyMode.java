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

import android.graphics.Canvas;
import android.graphics.Rect;

import androidx.annotation.AnyThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;

import org.drinkless.tdlib.Client;
import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.emoji.Emoji;
import org.thunderdog.challegram.emoji.EmojiInfo;
import org.thunderdog.challegram.loader.AvatarReceiver;
import org.thunderdog.challegram.loader.ImageLoader;
import org.thunderdog.challegram.loader.gif.GifBridge;
import org.thunderdog.challegram.tool.Paints;
import org.thunderdog.challegram.tool.Screen;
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
    Settings.KEY_EMERGENCY_MODE_DISABLE_PROFILE_PHOTOS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_STICKERS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_GIFS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_CUSTOM_EMOJI,
    Settings.KEY_EMERGENCY_MODE_DISABLE_LINK_PREVIEWS
  };

  public static final int INDEX_DISABLE_PROFILE_PHOTOS = 0;
  public static final int INDEX_DISABLE_STICKERS = 1;
  public static final int INDEX_DISABLE_GIFS = 2;
  public static final int INDEX_DISABLE_CUSTOM_EMOJI = 3;
  public static final int INDEX_DISABLE_LINK_PREVIEWS = 4;

  /**
   * Kind of remote content a file belongs to, see {@code ImageFile#setEmergencyKind(int)}
   * and {@code GifFile#setEmergencyKind(int)}. {@link #KIND_NONE} means the file is not affected
   * by Emergency Mode, which is also the default for everything that was not classified explicitly.
   */
  public static final int KIND_NONE = 0;
  public static final int KIND_STICKER = 1;
  public static final int KIND_GIF = 2;
  public static final int KIND_CUSTOM_EMOJI = 3;
  public static final int KIND_LINK_PREVIEW = 4;

  /** Cached state of every switch, one bit per index of {@link #KEYS}. */
  private static volatile int flags;

  private EmergencyMode () { }

  // Switches

  /** Profile photos of users, bots, groups and channels are neither requested nor displayed. */
  @AnyThread
  public static boolean isProfilePhotosDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_PROFILE_PHOTOS);
  }

  /** Stickers (including animated & video ones) are replaced with their emoji, and never downloaded. */
  @AnyThread
  public static boolean isStickersDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_STICKERS);
  }

  /** GIFs / animations are replaced with a placeholder and never downloaded. */
  @AnyThread
  public static boolean isGifsDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_GIFS);
  }

  /**
   * Custom emoji (animated & static, including emoji statuses) are replaced with their Unicode
   * counterpart, and the sticker sets behind them are never requested.
   */
  @AnyThread
  public static boolean isCustomEmojiDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_CUSTOM_EMOJI);
  }

  /** Link previews are neither built by the server nor painted by the app. */
  @AnyThread
  public static boolean isLinkPreviewsDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_LINK_PREVIEWS);
  }

  // Per-file classification

  @AnyThread
  public static boolean isKindDisabled (int kind) {
    switch (kind) {
      case KIND_STICKER:
        return isStickersDisabled();
      case KIND_GIF:
        return isGifsDisabled();
      case KIND_CUSTOM_EMOJI:
        return isCustomEmojiDisabled();
      case KIND_LINK_PREVIEW:
        return isLinkPreviewsDisabled();
      case KIND_NONE:
      default:
        return false;
    }
  }

  /**
   * @return Whether an image or animation of this kind must not be downloaded.
   * Used by {@link ImageLoader} and {@link GifBridge} right before a request reaches the server.
   */
  @AnyThread
  public static boolean isDownloadBlocked (int kind) {
    return isKindDisabled(kind);
  }

  /**
   * @return Whether a sticker must be replaced with its emoji (or with a placeholder).
   * Every switch is independent: stickers are controlled by the sticker switch,
   * while custom emoji (which are stickers internally) are controlled by the custom emoji switch.
   */
  @AnyThread
  public static boolean isStickerHidden (@Nullable TdApi.Sticker sticker) {
    return isCustomEmoji(sticker) ? isCustomEmojiDisabled() : isStickersDisabled();
  }

  /**
   * @return Whether a custom emoji with this {@code TdApi.Sticker} must be replaced
   * with its Unicode counterpart.
   */
  @AnyThread
  public static boolean isCustomEmojiHidden (@Nullable TdApi.Sticker sticker) {
    return isCustomEmojiDisabled();
  }

  @AnyThread
  private static boolean isCustomEmoji (@Nullable TdApi.Sticker sticker) {
    return sticker != null && sticker.fullType.getConstructor() == TdApi.StickerFullTypeCustomEmoji.CONSTRUCTOR;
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
    // Cancels files that are already queued or in flight.
    // Everything that was cancelled is requested again by its receiver,
    // and the receivers skip the request while the switch is on.
    ImageLoader.instance().cancelBlockedDownloads();
    GifBridge.instance().cancelBlockedFiles();
  }

  // Placeholders

  /**
   * Fills the given rectangle with the placeholder color.
   * Used wherever blocked content used to be painted, so no empty hole is left in the layout.
   */
  @AnyThread
  public static void drawPlaceholder (Canvas c, int left, int top, int right, int bottom) {
    c.drawRect(left, top, right, bottom, Paints.getPlaceholderPaint());
  }

  /**
   * Emergency Mode replacement of a sticker: its Unicode emoji when known, a blank rectangle otherwise.
   */
  @AnyThread
  public static void drawStickerPlaceholder (Canvas c, int left, int top, int right, int bottom, @Nullable EmojiInfo emoji) {
    if (emoji != null) {
      drawRect.set(left + Screen.dp(2), top + Screen.dp(2), right - Screen.dp(2), bottom - Screen.dp(2));
      Emoji.instance().draw(c, emoji, drawRect);
    } else {
      drawPlaceholder(c, left, top, right, bottom);
    }
  }

  private static final Rect drawRect = new Rect();

  // Root-level request filter

  /**
   * Installed as a {@link Client.Interceptor} on every TDLib client (see
   * {@code TdlibManager#modifyClient}), i.e. it runs <b>before</b> a function is handed to TDLib.
   * <p>
   * This is the absolute root of Emergency Mode: a function listed here never reaches the network,
   * no matter which screen or background task issued it. The caller receives an empty answer
   * instead (or a "not found" error, where an empty answer is not representable),
   * so UI code keeps working without any additional checks.
   */
  public static class ClientInterceptor implements Client.Interceptor {
    @Override
    public TdApi.Object intercept (TdApi.Function<?> query) {
      final int constructor = query.getConstructor();

      // Stickers: no sticker set, no sticker search, no sticker list is ever requested
      // A sticker set can also carry custom emoji, so it is blocked when either switch is on
      if ((isStickersDisabled() || isCustomEmojiDisabled()) && constructor == TdApi.GetStickerSet.CONSTRUCTOR) {
        return new TdApi.Error(404, "Not Found");
      }
      if (isStickersDisabled()) {
        switch (constructor) {
          case TdApi.GetStickers.CONSTRUCTOR:
          case TdApi.GetRecentStickers.CONSTRUCTOR:
          case TdApi.GetFavoriteStickers.CONSTRUCTOR:
          case TdApi.SearchStickers.CONSTRUCTOR:
            return emptyStickers();
          case TdApi.GetInstalledStickerSets.CONSTRUCTOR:
          case TdApi.SearchInstalledStickerSets.CONSTRUCTOR:
          case TdApi.GetArchivedStickerSets.CONSTRUCTOR:
          case TdApi.SearchStickerSets.CONSTRUCTOR:
          case TdApi.GetTrendingStickerSets.CONSTRUCTOR:
            return emptyStickerSets();
          default:
            break;
        }
      }

      // Custom & animated emoji: their content is delivered as stickers, so both the lookup
      // and the animation requests are blocked independently of the sticker switch
      if (isCustomEmojiDisabled()) {
        switch (constructor) {
          case TdApi.GetCustomEmojiStickers.CONSTRUCTOR:
            return emptyStickers();
          case TdApi.GetAnimatedEmoji.CONSTRUCTOR:
            return new TdApi.Error(404, "Not Found");
          default:
            break;
        }
      }

      // GIFs / animations
      if (isGifsDisabled() && constructor == TdApi.GetSavedAnimations.CONSTRUCTOR) {
        TdApi.Animations animations = new TdApi.Animations();
        animations.animations = new TdApi.Animation[0];
        return animations;
      }

      // Link previews: both the preview itself and instant views of web pages
      // are built by Telegram servers, i.e. they cost network traffic
      if (isLinkPreviewsDisabled()) {
        switch (constructor) {
          case TdApi.GetWebPageInstantView.CONSTRUCTOR:
          case TdApi.GetLinkPreview.CONSTRUCTOR:
            return new TdApi.Error(404, "Not Found");
          default:
            break;
        }
      }

      return null;
    }

    private static TdApi.Object emptyStickers () {
      TdApi.Stickers stickers = new TdApi.Stickers();
      stickers.stickers = new TdApi.Sticker[0];
      return stickers;
    }

    private static TdApi.Object emptyStickerSets () {
      TdApi.StickerSets sets = new TdApi.StickerSets();
      sets.sets = new TdApi.StickerSetInfo[0];
      return sets;
    }
  }
}
