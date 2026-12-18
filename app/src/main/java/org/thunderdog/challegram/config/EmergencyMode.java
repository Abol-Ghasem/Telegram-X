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
import android.util.SparseArray;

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
import org.thunderdog.challegram.telegram.TdlibManager;
import org.thunderdog.challegram.tool.Paints;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.widget.AvatarView;
import org.thunderdog.challegram.unsorted.Settings;

import java.util.Arrays;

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
    Settings.KEY_EMERGENCY_MODE_DISABLE_LINK_PREVIEWS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_NETWORK,
    Settings.KEY_EMERGENCY_MODE_DISABLE_WALLPAPERS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_CHAT_PREVIEWS,
    Settings.KEY_EMERGENCY_MODE_BLOCK_INLINE_BOTS,
    Settings.KEY_EMERGENCY_MODE_TEXT_ONLY,
    Settings.KEY_EMERGENCY_MODE_DISABLE_STICKER_PANELS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_REACTION_ANIMATIONS,
    Settings.KEY_EMERGENCY_MODE_DISABLE_AUTOPLAY,
    Settings.KEY_EMERGENCY_MODE_UPDATES_WHITELIST
  };

  public static final int INDEX_DISABLE_PROFILE_PHOTOS = 0;
  public static final int INDEX_DISABLE_STICKERS = 1;
  public static final int INDEX_DISABLE_GIFS = 2;
  public static final int INDEX_DISABLE_CUSTOM_EMOJI = 3;
  public static final int INDEX_DISABLE_LINK_PREVIEWS = 4;
  public static final int INDEX_DISABLE_NETWORK = 5;
  public static final int INDEX_DISABLE_WALLPAPERS = 6;
  public static final int INDEX_DISABLE_CHAT_PREVIEWS = 7;
  public static final int INDEX_BLOCK_INLINE_BOTS = 8;
  public static final int INDEX_TEXT_ONLY = 9;
  public static final int INDEX_DISABLE_STICKER_PANELS = 10;
  public static final int INDEX_DISABLE_REACTION_ANIMATIONS = 11;
  public static final int INDEX_DISABLE_AUTOPLAY = 12;
  public static final int INDEX_UPDATES_WHITELIST = 13;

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

  /**
   * Offline mode: every TDLib client is given {@code NetworkTypeNone}, so the app becomes offline
   * without losing the messages it already has. The system network type is remembered and restored
   * as soon as the switch is turned off.
   */
  @AnyThread
  public static boolean isNetworkDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_NETWORK);
  }

  /** Chat wallpapers & backgrounds (images and animations) are never downloaded. */
  @AnyThread
  public static boolean isWallpapersDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_WALLPAPERS);
  }

  /** The chat list does not request or paint media of message previews (custom emoji, reactions, statuses). */
  @AnyThread
  public static boolean isChatPreviewsDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_CHAT_PREVIEWS);
  }

  /** Inline bots & inline search results are never requested. */
  @AnyThread
  public static boolean isInlineBotsBlocked () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_BLOCK_INLINE_BOTS);
  }

  /**
   * Text-only mode: no image or animation is downloaded at all, whatever its kind.
   * The strongest switch of the screen — it implies every other content switch.
   */
  @AnyThread
  public static boolean isTextOnly () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_TEXT_ONLY);
  }

  /** Sticker & emoji panels do not prefetch categories, trending, recent or favorite stickers. */
  @AnyThread
  public static boolean isStickerPanelsDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_STICKER_PANELS);
  }

  /** Reaction animations and emoji statuses are neither requested nor painted. */
  @AnyThread
  public static boolean isReactionAnimationsDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_REACTION_ANIMATIONS);
  }

  /** GIFs and other animations are not played automatically: only a static preview is shown. */
  @AnyThread
  public static boolean isAutoplayDisabled () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_DISABLE_AUTOPLAY);
  }

  /**
   * Only the chats from the whitelist are allowed to receive chat-scoped updates.
   * Everything else (new messages, last message changes, content changes, typing actions, edits)
   * is dropped before it reaches the rest of the app, so neither the chat list
   * nor the media pipeline does any work for those chats until the user opens them.
   * <p>
   * An empty whitelist is treated as "not configured yet" and allows every chat,
   * so turning the switch on cannot silently freeze the whole app.
   */
  @AnyThread
  public static boolean isUpdatesWhitelistOnly () {
    return BitwiseUtils.hasFlag(flags, 1 << INDEX_UPDATES_WHITELIST);
  }

  // Per-account whitelist of chats that are allowed to receive updates

  private static final Object whitelistMutex = new Object();
  /** Cached, sorted ascending, per account id. Guarded by {@link #whitelistMutex}. */
  private static final SparseArray<long[]> whitelists = new SparseArray<>(1);

  private static String whitelistKey (int accountId) {
    return Settings.KEY_EMERGENCY_MODE_UPDATES_WHITELIST_CHATS + accountId;
  }

  private static long[] loadWhitelist (int accountId) {
    long[] chatIds = Settings.instance().getLongArray(whitelistKey(accountId));
    if (chatIds == null) {
      chatIds = new long[0];
    } else {
      Arrays.sort(chatIds);
    }
    whitelists.put(accountId, chatIds);
    return chatIds;
  }

  private static long[] whitelist (int accountId) {
    long[] chatIds = whitelists.get(accountId);
    return chatIds != null ? chatIds : loadWhitelist(accountId);
  }

  /** Sorted copy of the whitelist of the given account. */
  @AnyThread
  public static long[] getWhitelistedChats (int accountId) {
    synchronized (whitelistMutex) {
      return whitelist(accountId).clone();
    }
  }

  @AnyThread
  public static int getWhitelistedChatCount (int accountId) {
    synchronized (whitelistMutex) {
      return whitelist(accountId).length;
    }
  }

  @AnyThread
  public static boolean isChatWhitelisted (int accountId, long chatId) {
    if (chatId == 0) {
      return true;
    }
    synchronized (whitelistMutex) {
      return Arrays.binarySearch(whitelist(accountId), chatId) >= 0;
    }
  }

  @AnyThread
  public static void setChatWhitelisted (int accountId, long chatId, boolean whitelisted) {
    if (chatId == 0) {
      return;
    }
    synchronized (whitelistMutex) {
      final long[] current = whitelist(accountId);
      final int index = Arrays.binarySearch(current, chatId);
      final boolean present = index >= 0;
      if (present == whitelisted) {
        return;
      }
      final long[] updated;
      if (whitelisted) {
        updated = new long[current.length + 1];
        System.arraycopy(current, 0, updated, 0, current.length);
        updated[current.length] = chatId;
        Arrays.sort(updated);
      } else {
        updated = new long[current.length - 1];
        System.arraycopy(current, 0, updated, 0, index);
        System.arraycopy(current, index + 1, updated, index, current.length - index - 1);
      }
      persistWhitelist(accountId, updated);
    }
  }

  @AnyThread
  public static void setWhitelistedChats (int accountId, @Nullable long[] chatIds) {
    synchronized (whitelistMutex) {
      final long[] updated = chatIds != null ? chatIds.clone() : new long[0];
      Arrays.sort(updated);
      persistWhitelist(accountId, updated);
    }
  }

  private static void persistWhitelist (int accountId, long[] chatIds) {
    whitelists.put(accountId, chatIds);
    Settings.instance().putLongArray(whitelistKey(accountId), chatIds);
  }

  /**
   * Whether a chat-scoped update of the given chat may be processed.
   *
   * @param chatIsOpen whether the user is currently looking at the chat (always allowed)
   */
  @AnyThread
  public static boolean isChatUpdatesAllowed (int accountId, long chatId, boolean chatIsOpen) {
    if (chatId == 0 || !isUpdatesWhitelistOnly()) {
      return true;
    }
    if (chatIsOpen) {
      return true;
    }
    synchronized (whitelistMutex) {
      final long[] chatIds = whitelist(accountId);
      // An empty whitelist means "not configured yet": allow everything
      return chatIds.length == 0 || Arrays.binarySearch(chatIds, chatId) >= 0;
    }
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
    if (isTextOnly()) {
      // Text-only mode: nothing is downloaded, not even files of an unknown kind
      return true;
    }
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
    if (index == INDEX_UPDATES_WHITELIST) {
      // Nothing to cancel or re-request: the chat whitelist is checked for every incoming update,
      // and re-applying the other switches here would only cost avatar re-requests.
      return;
    }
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
    // Offline mode: pushes NetworkTypeNone to every running client (or restores the real type)
    TdlibManager.instance().applyEmergencyNetworkPolicy();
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

      // Text-only mode: nothing that carries media is ever requested
      // (DownloadFile is prevented by the loader, the functions below would otherwise fetch metadata)

      // Stickers: a sticker set can also carry custom emoji, so it is blocked when either switch is on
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
            return emptyStickerSets();
          case TdApi.GetTrendingStickerSets.CONSTRUCTOR:
            return emptyTrendingStickerSets();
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

      // Inline bots & inline search results
      if (isInlineBotsBlocked() && constructor == TdApi.GetInlineQueryResults.CONSTRUCTOR) {
        TdApi.InlineQueryResults results = new TdApi.InlineQueryResults();
        results.results = new TdApi.InlineQueryResult[0];
        results.nextOffset = "";
        return results;
      }

      // Sticker & emoji panels: no categories, no trending, no recent/favorite stickers
      if (isStickerPanelsDisabled()) {
        switch (constructor) {
          case TdApi.GetRecentStickers.CONSTRUCTOR:
          case TdApi.GetFavoriteStickers.CONSTRUCTOR:
          case TdApi.SearchStickers.CONSTRUCTOR:
            return emptyStickers();
          case TdApi.GetTrendingStickerSets.CONSTRUCTOR:
            return emptyTrendingStickerSets();
          case TdApi.GetEmojiCategories.CONSTRUCTOR: {
            TdApi.EmojiCategories categories = new TdApi.EmojiCategories();
            categories.categories = new TdApi.EmojiCategory[0];
            return categories;
          }
          default:
            break;
        }
      }

      // Reactions & emoji statuses
      if (isReactionAnimationsDisabled()) {
        switch (constructor) {
          case TdApi.GetCustomEmojiReactionAnimations.CONSTRUCTOR:
            return emptyStickers();
          case TdApi.GetThemedEmojiStatuses.CONSTRUCTOR:
          case TdApi.GetDefaultEmojiStatuses.CONSTRUCTOR: {
            TdApi.EmojiStatusCustomEmojis statuses = new TdApi.EmojiStatusCustomEmojis();
            statuses.customEmojiIds = new long[0];
            return statuses;
          }
          case TdApi.GetRecentEmojiStatuses.CONSTRUCTOR: {
            TdApi.EmojiStatuses statuses = new TdApi.EmojiStatuses();
            statuses.emojiStatuses = new TdApi.EmojiStatus[0];
            return statuses;
          }
          case TdApi.GetInstalledStickerSets.CONSTRUCTOR: {
            // The reaction & emoji status pickers only ever ask for custom emoji sets
            TdApi.GetInstalledStickerSets function = (TdApi.GetInstalledStickerSets) query;
            if (function.stickerType != null && function.stickerType.getConstructor() == TdApi.StickerTypeCustomEmoji.CONSTRUCTOR) {
              return emptyStickerSets();
            }
            break;
          }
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

    private static TdApi.Object emptyTrendingStickerSets () {
      TdApi.TrendingStickerSets sets = new TdApi.TrendingStickerSets();
      sets.sets = new TdApi.StickerSetInfo[0];
      return sets;
    }
  }
}
