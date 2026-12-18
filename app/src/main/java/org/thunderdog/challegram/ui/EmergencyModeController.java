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
package org.thunderdog.challegram.ui;

import android.content.Context;
import android.view.View;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.base.SettingView;
import org.thunderdog.challegram.config.EmergencyMode;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.BackHeaderButton;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.unsorted.Settings;
import org.thunderdog.challegram.v.CustomRecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Emergency Mode: kill-switches that stop the app from doing things it normally does.
 * <p>
 * The screen is fully data-driven: every switch is described by a {@link Switch} entry,
 * so adding a new one is a matter of adding an entry to {@link #SWITCHES},
 * its key to the {@link Settings} and its bit to {@link EmergencyMode}.
 */
public class EmergencyModeController extends RecyclerViewController<Void> implements View.OnClickListener {
  /**
   * Description of a single kill-switch.
   */
  public static class Switch {
    public final @IdRes int id;
    public final @StringRes int titleRes;
    public final @StringRes int subtitleRes;
    public final String settingsKey;

    public Switch (@IdRes int id, @StringRes int titleRes, @StringRes int subtitleRes, @NonNull String settingsKey) {
      this.id = id;
      this.titleRes = titleRes;
      this.subtitleRes = subtitleRes;
      this.settingsKey = settingsKey;
    }
  }

  private static final Switch[] SWITCHES = {
    new Switch(
      R.id.btn_emergencyDisableProfilePhotos,
      R.string.EmergencyDisableProfilePhotos,
      R.string.EmergencyDisableProfilePhotosInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_PROFILE_PHOTOS
    ),
    new Switch(
      R.id.btn_emergencyDisableStickers,
      R.string.EmergencyDisableStickers,
      R.string.EmergencyDisableStickersInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_STICKERS
    ),
    new Switch(
      R.id.btn_emergencyDisableGifs,
      R.string.EmergencyDisableGifs,
      R.string.EmergencyDisableGifsInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_GIFS
    ),
    new Switch(
      R.id.btn_emergencyDisableCustomEmoji,
      R.string.EmergencyDisableCustomEmoji,
      R.string.EmergencyDisableCustomEmojiInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_CUSTOM_EMOJI
    ),
    new Switch(
      R.id.btn_emergencyDisableLinkPreviews,
      R.string.EmergencyDisableLinkPreviews,
      R.string.EmergencyDisableLinkPreviewsInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_LINK_PREVIEWS
    ),
    new Switch(
      R.id.btn_emergencyDisableNetwork,
      R.string.EmergencyDisableNetwork,
      R.string.EmergencyDisableNetworkInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_NETWORK
    ),
    new Switch(
      R.id.btn_emergencyDisableWallpapers,
      R.string.EmergencyDisableWallpapers,
      R.string.EmergencyDisableWallpapersInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_WALLPAPERS
    ),
    new Switch(
      R.id.btn_emergencyDisableChatPreviews,
      R.string.EmergencyDisableChatPreviews,
      R.string.EmergencyDisableChatPreviewsInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_CHAT_PREVIEWS
    ),
    new Switch(
      R.id.btn_emergencyBlockInlineBots,
      R.string.EmergencyBlockInlineBots,
      R.string.EmergencyBlockInlineBotsInfo,
      Settings.KEY_EMERGENCY_MODE_BLOCK_INLINE_BOTS
    ),
    new Switch(
      R.id.btn_emergencyTextOnly,
      R.string.EmergencyTextOnly,
      R.string.EmergencyTextOnlyInfo,
      Settings.KEY_EMERGENCY_MODE_TEXT_ONLY
    ),
    new Switch(
      R.id.btn_emergencyDisableStickerPanels,
      R.string.EmergencyDisableStickerPanels,
      R.string.EmergencyDisableStickerPanelsInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_STICKER_PANELS
    ),
    new Switch(
      R.id.btn_emergencyDisableReactionAnimations,
      R.string.EmergencyDisableReactionAnimations,
      R.string.EmergencyDisableReactionAnimationsInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_REACTION_ANIMATIONS
    ),
    new Switch(
      R.id.btn_emergencyDisableAutoplay,
      R.string.EmergencyDisableAutoplay,
      R.string.EmergencyDisableAutoplayInfo,
      Settings.KEY_EMERGENCY_MODE_DISABLE_AUTOPLAY
    ),
    new Switch(
      R.id.btn_emergencyUpdatesWhitelist,
      R.string.EmergencyUpdatesWhitelist,
      R.string.EmergencyUpdatesWhitelistInfo,
      Settings.KEY_EMERGENCY_MODE_UPDATES_WHITELIST
    )
  };

  public EmergencyModeController (Context context, Tdlib tdlib) {
    super(context, tdlib);
  }

  @Override
  public int getId () {
    return R.id.controller_emergencyMode;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.EmergencyMode);
  }

  @Override
  protected int getBackButton () {
    return BackHeaderButton.TYPE_BACK;
  }

  private SettingsAdapter adapter;

  @Nullable
  private static Switch findSwitch (@IdRes int id) {
    if (id != 0) {
      for (Switch item : SWITCHES) {
        if (item.id == id) {
          return item;
        }
      }
    }
    return null;
  }

  @Override
  protected void onCreateView (Context context, CustomRecyclerView recyclerView) {
    this.adapter = new SettingsAdapter(this) {
      @Override
      protected void setValuedSetting (ListItem item, SettingView view, boolean isUpdate) {
        final Switch killSwitch = findSwitch(item.getId());
        if (killSwitch != null) {
          view.getToggler().setRadioEnabled(EmergencyMode.isEnabled(killSwitch.settingsKey), isUpdate);
        } else if (item.getId() == R.id.btn_emergencyUpdatesWhitelistChats) {
          final int count = EmergencyMode.getWhitelistedChatCount(tdlib.id());
          view.setData(count > 0 ? Lang.getString(R.string.EmergencyUpdatesWhitelistValue, String.valueOf(count)) : Lang.getString(R.string.EmergencyUpdatesWhitelistNone));
        }
      }
    };

    List<ListItem> items = new ArrayList<>(SWITCHES.length * 4);
    for (Switch killSwitch : SWITCHES) {
      items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
      items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, killSwitch.id, 0, killSwitch.titleRes));
      items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
      items.add(new ListItem(ListItem.TYPE_DESCRIPTION, 0, 0, killSwitch.subtitleRes));
      if (killSwitch.id == R.id.btn_emergencyUpdatesWhitelist) {
        items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
        items.add(new ListItem(ListItem.TYPE_VALUED_SETTING, R.id.btn_emergencyUpdatesWhitelistChats, 0, R.string.EmergencyUpdatesWhitelistChats));
        items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
      }
    }
    adapter.setItems(items.toArray(new ListItem[0]), false);

    recyclerView.setAdapter(adapter);
  }

  @Override
  public void onClick (View v) {
    final Switch killSwitch = findSwitch(v.getId());
    if (killSwitch != null) {
      final boolean enabled = adapter.toggleView(v);
      EmergencyMode.setEnabled(killSwitch.settingsKey, enabled);
      return;
    }
    if (v.getId() == R.id.btn_emergencyUpdatesWhitelistChats) {
      navigateTo(new EmergencyUpdatesChatsController(context, tdlib));
    }
  }

  @Override
  public void onPrepareToShow () {
    super.onPrepareToShow();
    if (adapter != null) {
      // The whitelist may have been edited on the picker screen
      adapter.updateValuedSettingById(R.id.btn_emergencyUpdatesWhitelistChats);
    }
  }
}
