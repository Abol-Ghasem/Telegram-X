# Emergency Mode

Emergency Mode is a screen with kill-switches that make Telegram X stop doing something.
Every switch is independent of the others, lives in **Settings → Emergency Mode**
and is applied instantly, without a restart:

| Switch | Effect |
| --- | --- |
| **Disable profile photos** | Never request or display profile pictures. Avatars show initials only. |
| **Disable stickers** | Stickers (static, animated, video) are replaced with their emoji — or with a blank rectangle when the emoji is unknown. Sticker sets, sticker search and recent/favorite stickers are never requested. |
| **Disable GIFs and animations** | GIFs / animations are replaced with a blank rectangle. Their files, thumbnails and saved-animation list are never requested. |
| **Disable custom & animated emoji** | Custom emoji (animated and static), emoji statuses and custom-emoji reactions are replaced with their Unicode counterpart. `GetCustomEmojiStickers` / `GetAnimatedEmoji` are never sent. |
| **Disable link previews** | Outgoing messages are sent with `LinkPreviewOptions.isDisabled = true`, so the server never builds a preview. `GetLinkPreview`, `GetWebPageInstantView` and preview media of already received messages are dropped, and `TGWebPage` renders text only. |
| **Offline mode** | Every TDLib client receives `NetworkTypeNone`, and the connection watcher reports "no network", so nothing is sent and no background task schedules network work. The real network type is remembered and restored when the switch is turned off. |
| **Disable wallpapers & backgrounds** | Chat wallpapers and background patterns (including animated ones) are never downloaded; chats fall back to the plain theme color. |
| **Disable chat list previews** | The chat list does not request anything to build message previews: no custom emoji, no reactions, no emoji statuses. |
| **Block inline bots & inline search** | `GetInlineQueryResults` is answered with an empty result, so inline bots, inline sticker/GIF search and inline location search cost no traffic. |
| **Text only mode** | No `ImageFile`/`GifFile` is downloaded at all — photos, sticker and video thumbnails, GIFs, avatars, wallpapers. It overrides every other content switch. |
| **No sticker panel preloading** | The sticker/emoji panels do not fetch categories, trending, recent or favorite stickers, and panel search is disabled; packs are fetched only when opened. |
| **Disable reactions & emoji statuses** | Reaction animations and emoji statuses are neither downloaded nor displayed: reactions fall back to their static image and the status disappears; the reaction/status pickers do not fetch custom emoji sets. |
| **Disable autoplay of GIFs** | Animations are not downloaded or played automatically — only the static preview is shown; playing a GIF becomes a user action (open the viewer). |
| **Update only selected chats** | Chat-scoped updates (`UpdateNewMessage`, `UpdateChatLastMessage`, `UpdateMessageContent`, `UpdateMessageEdited`, `UpdateChatAction`) are dropped for every chat outside the per-account whitelist. Those chats stay frozen — no new messages, no preview or order changes, no media pipeline work — until the user opens them. |

Implementation notes, the full call-site audit and the known limitations are below.

---

## 1. State & hot path

| Piece | Location |
| --- | --- |
| Persisted keys | `Settings.KEY_EMERGENCY_MODE_DISABLE_*` (`unsorted/Settings.java`) — one boolean per switch |
| Cached flags | `EmergencyMode.flags` — one `static volatile int`, one bit per switch |
| Public API | `config/EmergencyMode.java` — `isProfilePhotosDisabled()`, `isStickersDisabled()`, `isGifsDisabled()`, `isCustomEmojiDisabled()`, `isLinkPreviewsDisabled()`, `isEnabled(key)`, `setEnabled(key, value)` |
| Restore | `Settings.init()` → `EmergencyMode.restore(this)` right after the database is opened |
| Screen | `ui/EmergencyModeController.java` (`R.id.controller_emergencyMode`) |

* Checking a switch is a volatile read + bit test, no `Settings`/LevelDB access.
* `setEnabled` writes the cached flag **first** (so every thread sees the new state immediately),
  then persists via `Settings.instance().putBoolean(key, value)`, then applies the change on the UI thread.
* Persistence uses the ordinary boolean mechanism of `Settings` (the same one as every other checkbox).
* Unknown keys are programming errors and throw `IllegalArgumentException`, so a switch can never be
  "enabled" without an implementation behind it.

The persisted state is restored before any avatar can be requested: `Settings` is opened during
`TG` initialisation, before accounts are loaded and before any controller is created.

---

## 2. Enforcement layers

Defense in depth — a missed call site on one layer is still caught by the next one. Layers are listed
from the narrowest common path (root) to the leaves.

### Layer 0 — TDLib client interceptor (absolute root)

`EmergencyMode.ClientInterceptor` is installed with `Client.setInterceptor(...)` in
`TdlibManager.modifyClient`, i.e. **inside** the TDLib client of every account. The interceptor runs
before a function is handed to TDLib, so a blocked function never reaches the network — whatever screen,
background task or third-party code issued it. The caller receives an empty answer
(`Stickers`/`StickerSets`/`Animations` with no items) or `TdApi.Error(404)`, so existing UI code keeps
working without extra checks.

| Switch | Intercepted functions |
| --- | --- |
| Stickers | `GetStickerSet`, `GetStickers`, `GetRecentStickers`, `GetFavoriteStickers`, `SearchStickers`, `GetInstalledStickerSets`, `SearchInstalledStickerSets`, `GetArchivedStickerSets`, `SearchStickerSets`, `GetTrendingStickerSets` |
| Custom & animated emoji | `GetCustomEmojiStickers`, `GetAnimatedEmoji`, `GetStickerSet` (a sticker set also carries custom emoji) |
| GIFs | `GetSavedAnimations` |
| Link previews | `GetLinkPreview`, `GetWebPageInstantView` |
| Inline bots | `GetInlineQueryResults` (empty result) |
| Sticker panels | `GetEmojiCategories`, `GetTrendingStickerSets`, `GetRecentStickers`, `GetFavoriteStickers`, `SearchStickers` |
| Reactions & statuses | `GetCustomEmojiReactionAnimations`, `GetThemedEmojiStatuses`, `GetDefaultEmojiStatuses`, `GetRecentEmojiStatuses`, `GetInstalledStickerSets` (custom emoji only) |

Because the interceptor is set on the client, it also protects code paths that call `client.send(...)`
directly, bypassing `Tdlib.send(...)`.

### Layer 1 — loader (root): `ImageLoader` / `GifBridge`

* Every avatar `ImageFile`/`GifFile` is marked with `setIsAvatar(true)` at creation
  (`ImageFile.FLAG_IS_AVATAR`, `GifFile.FLAG_IS_AVATAR`).
* Every other file that belongs to a switch is tagged with `setEmergencyKind(EmergencyMode.KIND_*)`
  (`ImageFile.emergencyKind`, `GifFile.emergencyKind`). `GifFile` classifies itself in its constructors:
  `TdApi.Animation` → `KIND_GIF`, `TdApi.Sticker` → `KIND_STICKER`/`KIND_CUSTOM_EMOJI`,
  `TdApi.StickerFormat` → `KIND_STICKER`. The default (`KIND_NONE`) means "not affected".
* `ImageLoader.requestFile(...)` and `GifBridge.requestFile(...)` return **before** any actor, watcher,
  `DownloadFile` or worker entry is created when `file.isBlockedByEmergencyMode()` is true. Since
  `ImageThread`, `downloadFilePersistent`, `ImageActor` and `GifActor` are only reachable through
  `requestFile`, no blocked download can be created or queued while a switch is on — no matter which
  screen asks for it.
* `ImageLoader.cancelBlockedDownloads()` and `GifBridge.cancelBlockedFiles()` cancel whatever was already
  queued or in flight when a switch is flipped.

### Layer 2 — avatar file factories

Every place that turns a `ProfilePhoto`/`ChatPhotoInfo`/`User`/`Chat` into an `ImageFile` returns
`null` when the switch is on, so callers fall back to their existing "no photo" branch
(colored initials placeholder):

| Factory | File |
| --- | --- |
| `TD.getAvatar(Tdlib, User/ProfilePhoto/Chat/ChatPhotoInfo)` | `data/TD.java` |
| `Tdlib.chatAvatar(...)` | `telegram/Tdlib.java` |
| `TdlibCache.userAvatar(...)` | `telegram/TdlibCache.java` |
| `TdlibAccount.getAvatarFile(...)` (account switcher, own avatar) | `telegram/TdlibAccount.java` |
| `DoubleTextWrapper.setPhoto(...)` (chat/member/contact rows) | `data/DoubleTextWrapper.java` |
| `TGUser.imageFile` | `data/TGUser.java` |
| `UserContext.imageFile` | `data/UserContext.java` |
| `TGMessageContact.avatar` (contact cards in messages) | `data/TGMessageContact.java` |
| `TGStorageStats.avatarFile` (storage usage rows) | `data/TGStorageStats.java` |
| `TripleAvatarView` (multi-user headers) | `widget/TripleAvatarView.java` |
| `AvatarView.setPhoto(...)` (call screen, profile overlay, chat sender button) | `widget/AvatarView.java` |
| `PageBlockRichText` embedded-post author photo | `data/PageBlockRichText.java` |
| `MediaItem` profile photo / chat photo viewers | `mediaview/data/MediaItem.java` |
| `MediaCellView.requestImage(...)` (media viewer cells) | `mediaview/MediaCellView.java` |

### Layer 3 — `AvatarReceiver`

`AvatarReceiver.requestResources(...)` short-circuits into `requestEmergencyPlaceholder()` when the switch
is on: it never creates an `ImageFile`/`GifFile`, never requests a photo list, never asks for the full
`ProfilePhoto` (which is only fetched to download the big photo) and never touches the mini-thumbnail.
It renders exactly the same placeholder an account without a photo would render.

This single choke point covers every avatar surface that is drawn through `ComplexReceiver`:
chat list, chat header, message avatars, contacts/search/member lists, forwards/replies, reaction and
poll-voter avatars, share sheet, account switcher, group calls, profile screens, media viewer avatars.

Note: the profile-photo gallery (`MediaViewController` `MODE_PROFILE`) is not opened and its
`GetUserProfilePhotos` request is blocked — see layer 4.

### Layer 4 — TDLib request wrapper

`Tdlib.send` / `Tdlib.sendOptional` drop `TdApi.GetUserProfilePhotos` (the only app-side call that exists
solely to fetch profile pictures) when the switch is on. `MediaViewController.loadChunk` also returns early
for `MODE_PROFILE`, and `openFromProfile`/`openFromChat` refuse to open the photo viewer.

Everything else — including `DownloadFile` of message media, stickers, GIFs, files — is **not** blocked
here: the switch must never affect non-avatar downloads.

`Tdlib.downloadMyProfilePhoto` (own avatar pre-download) and `TdlibContactManager`'s "registered contacts"
avatar pre-download (the only raw `DownloadFile` calls for avatars outside the loader) are guarded too.

### Layer 5 — notifications & shortcuts

`TdlibNotificationUtils.buildLargeIcon(...)` nulls the avatar file and never calls `syncFile`/`DownloadFile`
when the switch is on, so notification large icons, `Person` icons, call notifications and launcher/Direct
Share shortcuts get the colored initials icon. `TdlibNotificationStyle` passes `null` avatar files instead of
`user.profilePhoto.small` / `chat.photo.small` as well.

---

### Layer 6 — content rendering (stickers, GIFs, custom emoji, link previews)

Files are gated twice — at creation and at request time — and the UI paints the replacement instead of
the missing file:

| Content | Creation is skipped | Fallback painted |
| --- | --- | --- |
| Sticker in a message | `TGMessageSticker.Representation.setSticker` (no `ImageFile`/`GifFile` at all), `requestFiles` clears the receivers | `EmergencyMode.drawStickerPlaceholder` — the Unicode emoji of the sticker, or a blank rectangle |
| Sticker anywhere else | `TGStickerObj.set` / `getFullImage` / `getPreviewAnimation` / `getFullAnimation` / `getPremiumFullAnimation` return `null` | existing "no sticker" branch |
| GIF / animation | `MediaWrapper.setAnimation` (no target `GifFile`, no preview), `TGWebPage` for link-preview GIFs | blank rectangle in `MediaWrapper.draw`, `GifReceiver` placeholder elsewhere |
| Custom emoji in text | `CustomEmojiSpanImpl.isCustomEmoji()` returns `false` → the span behaves like a regular emoji; `prepareCustomEmoji` never builds a `ComplexMediaItemCustomEmoji`; `TdlibEmojiManager.requestData` returns immediately | the Unicode `EmojiInfo` of the span (base `EmojiSpanImpl.drawEmoji`) |
| Link preview | `MessagesController.takeOutputLinkPreviewOptions` returns `isDisabled = true`; `TGWebPage` skips `setBigPhoto`/`setSmallMedia`/`buildGif`; `helper/LinkPreview` never sends `GetLinkPreview` | site name / title / description only |
| Chat wallpaper | `TGBackground` skips the document/preview/minithumbnail files; `WallpaperComponent` drops preview backgrounds | theme fill color |
| Chat list preview | `ChatView.requestTextContent` / `requestEmojiStatus` / `requestReactionFiles` clear their receivers | plain text preview |
| Reaction animation | `TGStickerObj.isAnimated()` is `false` for custom reactions, `getPreviewAnimation`/`getFullAnimation`/`getPremiumFullAnimation` return `null` | static sticker preview |
| Emoji status | `EmojiStatusHelper.updateEmoji…` calls `clear()` before building the status | nothing (premium star only) |
| Autoplay | `MediaWrapper.setAnimation` does not create `targetGifFile`, so `GifActor` never issues `DownloadFile` | static preview of the animation |
| Offline mode | `TdlibManager.effectiveNetworkType` / `networkType()` / `resendNetworkType` / `onConnectionAwake` + `WatchDog` | the app behaves like a device without network |
| Text only | `EmergencyMode.isDownloadBlocked` returns `true` for every kind → both loaders refuse every file | placeholders everywhere |

Every switch is independent: custom emoji are stickers internally, but they are controlled by the
custom-emoji switch only (`EmergencyMode.isStickerHidden` checks `TdApi.StickerTypeCustomEmoji`).

---

## 3. Live toggle (no restart)

`EmergencyMode.setEnabled` → `apply()` on the UI thread:

1. `AvatarReceiver.invalidateAll()` — every avatar receiver in the process (weak set) re-runs
   `requestResources`, which either requests the placeholder (switch on) or requests the real files again
   (switch off). Cancelling the receiver's `ComplexReceiver` cancels queued & in-flight avatar actors.
2. `AvatarView.invalidateAll()` — views that cache their own `ImageFile` (call screen, profile overlay,
   chat sender button, account header) re-request their avatar through the same factories.
3. `ImageLoader.cancelAvatarDownloads()` (switch on only) — drops every avatar actor that survived,
   cancels its TDLib download (`CancelDownloadFile`) and notifies its watchers, so nothing keeps downloading
   in the background.

No disk cache is deleted: turning the switch off shows the cached photos immediately, and turning it on
leaves the files on disk for later.

Surfaces that are rebuilt from scratch when their data changes (chat list rows, `DoubleTextWrapper`-based
lists, `TripleAvatarView`, `MediaItem`) pick up the new state on their next bind; they never download while
the switch is on because the loader and the factories check the flag at request time.

---

## 4. Decisions & edge cases

* **Animated profile photos** (`.tgs`/`.webm` chat photo animations) are treated as profile photos and are
  blocked (layer 1 + `AvatarReceiver`).
* **Stickers and emoji** are *not* profile photos: custom-emoji/sticker rendering is untouched, and
  "user uploaded his own photo" flows (avatar picker, `EditProfileController`, `AvatarPickerManager`) are
  untouched, because uploading is not a request for somebody else's photo. A preview of the photo being
  uploaded is shown only inside the picker that the user opened himself.
* **Profile photo mini-thumbnails** are suppressed as well (they are part of the photo, and the switch says
  "always colored-initials placeholder even if a cached/minithumbnail exists").
* **Message media, web page photos, article images, wallpapers, stickers, GIFs** are not affected — the
  switch is about profile pictures only.
* **Own profile photo** is hidden like any other avatar (it is a profile picture); it just is not
  re-downloaded.
* **Already running downloads** are cancelled on toggle-on (`CancelDownloadFile`); files already on disk are
  kept.
* **Group/channel avatars** (`ChatPhotoInfo`) are covered exactly like user avatars.
* **Account switcher / own account row** uses `TdlibAccount.getAvatarFile`, gated at the factory, and its
  placeholder comes from `TdlibAccount.getAvatarPlaceholderMetadata()`.

---

## 5. Adding a new switch

1. Add the key constant in `unsorted/Settings.java` (`KEY_EMERGENCY_MODE_...`).
2. Append it to `EmergencyMode.KEYS` (order must never change; append only) and expose an
   `isXxx()` accessor that reads the cached flag.
3. Check it from the hot path(s) — one place at the narrowest common path is better than many.
4. Add the strings to `app/src/main/res/values/strings.xml` and the ids to `res/values/ids.xml`.
5. Add one `EmergencyModeController.Switch(id, titleRes, subtitleRes, settingsKey)` entry to `SWITCHES`.

The screen is fully data-driven, so no layout or adapter changes are needed.

---

## 6. Verification

* Static: all touched files parse (`javalang`); the only parse failures are 4 files that already fail on
  `main` because the parser does not support Java 17 `instanceof` patterns (`TD.java`, `MediaItem.java`,
  `Tdlib.java`, `TdlibNotificationUtils.java`).
* Layer completeness: the audit above lists every `ImageFile`/`GifFile` creation that represents a profile
  photo, every `AvatarReceiver` entry point, the only `GetUserProfilePhotos` call, and every raw
  `DownloadFile` call that targets an avatar.
* Compile verification: the GitHub Actions workflow built the release APK for `arm64`
  (`:app:assembleLatestRelease`, task graph of 239 tasks: Kotlin, Java, CMake/NDK, cargo/tlottie,
  R8, packaging, signing) successfully on 2026-12-17
  (run `50087129407`, artifact `telegram-x-emergency-mode-arm64-release`, 33 915 992 bytes).
  The one compile error found by that build — an assigned parameter captured by a lambda in
  `MediaCellView.requestImage` — was fixed in `bd1f04c`.
* The content switches (stickers / GIFs / custom emoji / link previews) were verified the same way:
  run `50123128569` built `d2e905f` successfully and published release
  `emergency-mode-d2e905f7` (`Telegram-X-0.29.3.1838-arm64-v8a.apk`, 61 075 610 bytes +
  `SHA256SUMS.txt`). The first attempt (`853d8ec`) failed with two `cannot find symbol` errors,
  because `TdApi.Sticker` has no `type` field: custom emoji are detected through
  `TdApi.Sticker.fullType` (`StickerFullTypeCustomEmoji`).
* The eight data-saving switches (offline mode, wallpapers, chat previews, inline bots, text only,
  sticker panels, reactions & statuses, autoplay) were verified the same way: run `50144361457` built
  `3f600ba` on the first attempt and published release `emergency-mode-3f600ba6`
  (`Telegram-X-0.29.3.1838-arm64-v8a.apk`, 61 078 682 bytes + `SHA256SUMS.txt`).
  While implementing them, a latent bug of the previous iteration was found and fixed:
  `GetTrendingStickerSets` returns `TdApi.TrendingStickerSets`, not `TdApi.StickerSets`, so the empty
  answer used to be of the wrong type and would have caused a `ClassCastException`.
* Runtime verification (zero download requests on a device) still needs the APK to be installed and
  observed; see section 7 and the APK published on the Releases page.

## 7. Building the APK

The repository needs a full Android SDK + NDK + Rust toolchain and >5 GB of disk, so the CI workflow
`.github/workflows/build-apk.yml` builds a single-ABI APK:

1. Push the branch (`arena/**` branches build automatically) or run the workflow manually
   (*Actions → Build APK → Run workflow*), choosing `release`/`debug` and the ABI.
2. Add repository secrets (Settings → Secrets and variables → Actions):
   * `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` — required for an APK that can actually log in.
   * optionally `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` to sign with your own
     keystore. Without them the workflow generates a throwaway keystore.
3. Download the APK from the *Releases* page (the workflow publishes
   `emergency-mode-<commit>` with the APK and `SHA256SUMS.txt`) or from the run's artifacts.
4. Install: `adb install -r telegram-x-*.apk`, after uninstalling the official Telegram X if it is
   installed (different signing key, same `applicationId`).

The `applicationId` is intentionally **not** changed (`org.thunderdog.challegram`): Firebase/push keep
working, but the APK is signed with a different key than the official Telegram X, so the official app must be
uninstalled before installing this build (the same is true for any fork build).

---

## 8. Chat update whitelist

The only switch that is not a global boolean: it decides **which chats** may receive updates.

| Piece | Location |
| --- | --- |
| Toggle | `Settings.KEY_EMERGENCY_MODE_UPDATES_WHITELIST` → `EmergencyMode.isUpdatesWhitelistOnly()` (bit `INDEX_UPDATES_WHITELIST`) |
| Whitelist storage | `Settings.KEY_EMERGENCY_MODE_UPDATES_WHITELIST_CHATS + accountId` as a `long[]` (sorted), cached per account in `EmergencyMode.whitelists` and guarded by `whitelistMutex` |
| Decision | `EmergencyMode.isChatUpdatesAllowed(accountId, chatId, chatIsOpen)` |
| Enforcement | `Tdlib.processUpdate` — the single gateway of every TDLib update |
| Picker screen | `ui/EmergencyUpdatesChatsController` (`R.id.controller_emergencyUpdatesChats`), opened from the row under the switch |

### How it works

```
TDLib thread → Tdlib.processUpdate(context, update)
                 └─ isUpdateSuppressedByEmergencyMode(update)
                      ├─ switch off                → process as usual
                      ├─ update is not chat-scoped → process as usual
                      └─ chatId != 0
                           ├─ chat is open (isChatOpen)     → process
                           ├─ chat is in the whitelist      → process
                           ├─ whitelist is empty            → process (not configured yet)
                           └─ otherwise                     → drop the update, nothing happens
```

Everything happens before the `switch` of `processUpdate`, so a dropped update never reaches the
chat list, the message storage, the notification previews or the media pipeline — there is exactly one
place to audit, and no per-screen filtering.

### Why nothing is lost

* A chat is always allowed while the user is looking at it: `Tdlib.isChatOpen(chatId)` is set by
  `OpenChat` (see `Tdlib.openChat`), which is sent before the chat screen loads its content.
* On opening, the chat screen loads its history through `getChatHistory` and the chat itself through
  `GetChat` (see `Tdlib.loadChats` / `Tdlib.chat(long, RunnableData)`), so a chat that was frozen for
  hours shows the current state immediately, without waiting for any missed update.
* Updates that are *not* chat-scoped (account, connection, calls, notification state) are never touched,
  so the client keeps working normally.
* `UpdateChatReadInbox`, `UpdateDeleteMessages`, `UpdateNotification*`, `UpdateMessageSendSucceeded`
  are deliberately **not** filtered: unread counters, deletions and notifications stay correct, and
  neither of them downloads media.

### Decisions & edge cases

* **Empty whitelist = everything is allowed.** Turning the switch on before choosing any chat must not
  silently freeze the whole app.
* **The whitelist is per account**, because chat identifiers are. The key is suffixed with `accountId`.
* **The whitelist is applied immediately**, there is no save button: each row of the picker writes
  through `EmergencyMode.setChatWhitelisted`, and *Select all / Deselect all* writes the whole array.
* **Archived / hidden chats** are still listed in the picker: the list is the main chat list plus every
  whitelisted chat that is not part of it.
* **The picker loads no avatars**, only titles, so configuring the list costs no traffic by itself.

### Honest limitations

* TDLib still *delivers* the dropped updates over the wire (they are a few hundred bytes of metadata
  each). There is no `SetChatPaused` in this TDLib version, so client-side filtering is the only option.
  The real savings are the media, thumbnail and preview work that the dropped updates would trigger.
* Notification previews are built from `UpdateNotification`, which is not filtered: if notifications are
  enabled for an unselected chat, its notification text (and its small avatar) still arrive.
* A frozen chat may briefly show its previous preview and position while its unread badge already
  changed — this is expected: the preview is refreshed when the chat is opened.
