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

import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.base.SettingView;
import org.thunderdog.challegram.config.EmergencyMode;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.BackHeaderButton;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibChatList;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.v.CustomRecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Emergency Mode: picks the chats that are allowed to receive updates.
 * <p>
 * The list is the main chat list of the current account plus every chat that is already
 * in the whitelist but is not part of the main list (archived chats, for example).
 * Changes are persisted immediately, so there is nothing to save or to confirm.
 */
public class EmergencyUpdatesChatsController extends RecyclerViewController<Void> implements View.OnClickListener {
  private SettingsAdapter adapter;
  private final List<TdApi.Chat> chats = new ArrayList<>();
  private int loadedChatListSize;

  public EmergencyUpdatesChatsController (Context context, Tdlib tdlib) {
    super(context, tdlib);
  }

  @Override
  public int getId () {
    return R.id.controller_emergencyUpdatesChats;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.EmergencyUpdatesWhitelist);
  }

  @Override
  protected int getBackButton () {
    return BackHeaderButton.TYPE_BACK;
  }

  @Override
  protected void onCreateView (Context context, CustomRecyclerView recyclerView) {
    this.adapter = new SettingsAdapter(this) {
      @Override
      protected void setValuedSetting (ListItem item, SettingView view, boolean isUpdate) {
        if (item.getViewType() == ListItem.TYPE_CHECKBOX_OPTION) {
          view.findCheckBox().setChecked(item.isSelected(), isUpdate);
        }
      }
    };
    listItems();
    recyclerView.setAdapter(adapter);
    loadChats();
  }

  // Data

  private void loadChats () {
    final TdlibChatList chatList = tdlib.chatList(new TdApi.ChatListMain());
    chatList.getChats(null, entries -> {
      final List<TdApi.Chat> loaded = new ArrayList<>(entries.size());
      for (TdlibChatList.Entry entry : entries) {
        loaded.add(entry.chat);
      }
      UI.post(() -> setChats(loaded, false));
    });
    chatList.loadAtLeast(null, 30, 60, () -> {
      final List<TdApi.Chat> loaded = new ArrayList<>();
      chatList.iterate(chat -> loaded.add(chat));
      UI.post(() -> setChats(loaded, true));
    });
  }

  private void setChats (List<TdApi.Chat> loaded, boolean replace) {
    if (isDestroyed()) {
      return;
    }
    if (replace && loaded.size() < loadedChatListSize) {
      return;
    }
    loadedChatListSize = loaded.size();
    chats.clear();
    chats.addAll(loaded);
    final Set<Long> known = new HashSet<>(chats.size());
    for (TdApi.Chat chat : chats) {
      known.add(chat.id);
    }
    // Whitelisted chats that are not part of the main list (archived ones, for example)
    final long[] whitelisted = EmergencyMode.getWhitelistedChats(tdlib.id());
    final List<Long> missing = new ArrayList<>(0);
    for (long chatId : whitelisted) {
      if (!known.contains(chatId)) {
        missing.add(chatId);
      }
    }
    if (!missing.isEmpty()) {
      final long[] missingIds = new long[missing.size()];
      for (int i = 0; i < missingIds.length; i++) {
        missingIds[i] = missing.get(i);
      }
      chats.addAll(tdlib.chats(missingIds));
    }
    listItems();
  }

  private void listItems () {
    if (adapter == null) {
      return;
    }
    final int accountId = tdlib.id();
    final List<ListItem> items = new ArrayList<>(chats.size() + 6);
    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_CHECKBOX_OPTION, R.id.btn_selectAll, 0, R.string.SelectAll, R.id.btn_selectAll, !chats.isEmpty() && EmergencyMode.getWhitelistedChatCount(accountId) >= chats.size()));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
    items.add(new ListItem(ListItem.TYPE_DESCRIPTION, 0, 0, R.string.EmergencyUpdatesWhitelistPickerInfo));
    if (chats.isEmpty()) {
      items.add(new ListItem(ListItem.TYPE_INFO, 0, 0, R.string.EmergencyUpdatesWhitelistEmpty));
    } else {
      for (TdApi.Chat chat : chats) {
        items.add(new ListItem(
          ListItem.TYPE_CHECKBOX_OPTION,
          R.id.btn_emergencyUpdatesChat,
          0,
          tdlib.chatTitle(chat),
          R.id.btn_emergencyUpdatesChat,
          EmergencyMode.isChatWhitelisted(accountId, chat.id)
        ).setData(chat));
      }
    }
    adapter.setItems(items.toArray(new ListItem[0]), true);
  }

  // Selection

  private @Nullable ListItem listItemFor (View v) {
    if (v.getTag() instanceof ListItem) {
      return (ListItem) v.getTag();
    }
    final int position = getRecyclerView().getChildAdapterPosition(v);
    if (position < 0 || position >= adapter.getItems().size()) {
      return null;
    }
    return adapter.getItems().get(position);
  }

  private void updateSelectAllState () {
    final int accountId = tdlib.id();
    boolean allSelected = !chats.isEmpty();
    for (TdApi.Chat chat : chats) {
      if (!EmergencyMode.isChatWhitelisted(accountId, chat.id)) {
        allSelected = false;
        break;
      }
    }
    final List<ListItem> items = adapter.getItems();
    for (int i = 0; i < items.size(); i++) {
      final ListItem item = items.get(i);
      if (item.getId() == R.id.btn_selectAll && item.isSelected() != allSelected) {
        item.setSelected(allSelected);
        adapter.updateValuedSettingByPosition(i);
        break;
      }
    }
  }

  @Override
  public void onClick (View v) {
    final ListItem item = listItemFor(v);
    if (item == null) {
      return;
    }
    if (item.getId() == R.id.btn_selectAll) {
      final boolean selected = adapter.toggleView(v);
      item.setSelected(selected);
      final int accountId = tdlib.id();
      if (selected) {
        final long[] chatIds = new long[chats.size()];
        for (int i = 0; i < chatIds.length; i++) {
          chatIds[i] = chats.get(i).id;
        }
        EmergencyMode.setWhitelistedChats(accountId, chatIds);
      } else {
        EmergencyMode.setWhitelistedChats(accountId, null);
      }
      listItems();
    } else if (item.getId() == R.id.btn_emergencyUpdatesChat && item.getData() instanceof TdApi.Chat) {
      final TdApi.Chat chat = (TdApi.Chat) item.getData();
      final boolean selected = adapter.toggleView(v);
      item.setSelected(selected);
      EmergencyMode.setChatWhitelisted(tdlib.id(), chat.id, selected);
      updateSelectAllState();
    }
  }
}
