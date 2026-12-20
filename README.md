# Tiktok Hand

A lightweight, **client-side** Minecraft `26.1 – 26.4.1` Fabric mod that puts a working smartphone with TikTok in your left hand — built from the ground up with **privacy, isolation, and transparency** in mind.

Works on **Windows**, **Linux**, and **macOS**. Player items, off-hand slots, and server state are never modified.

---

## Security & Privacy First

Because this mod runs a real local Chromium/Chrome instance, it is designed so you can **verify and control everything it touches**:

- **No automatic PC scanning:** The mod never searches your filesystem or registry for installed browsers. You explicitly choose your Chrome executable once (using the native system file picker or by pasting the path from `chrome://version`), and the mod only ever uses that path (`<game-dir>/tiktokmod/chrome-path.txt`).
- **Completely isolated profile:** The in-game phone uses its own dedicated profile directory at `<game-dir>/tiktokmod/chrome-profile` (with `rwx------` permissions on Linux/macOS). Your personal browser profile, bookmarks, passwords, history, and cookies are **never read or touched**.
- **No open debugging ports:** The mod talks to Chrome exclusively through **anonymous OS pipes** (`--remote-debugging-pipe` on Linux/macOS, inherited pipe handles on Windows). No TCP port (such as `localhost:9222`) is ever opened, so no other local program can attach to your session.
- **Strict domain allowlist & no downloads:** Inside the in-game phone, top-level navigation is locked to `tiktok.com`, resource requests are filtered against an explicit TikTok/CDN allowlist (`TikTokSites.java`), extensions and sync are disabled, and all file downloads are blocked (`deny`).
- **Safe in-memory sign-in:** Signing in opens a temporary visible Chrome window in a separate `tiktokmod/login-profile` folder. Once you log in, only TikTok-domain cookies are passed **directly in memory** over a local pipe to the in-game browser (never saved as plaintext files), the login window closes automatically, and `login-profile` is deleted. Cookies from third-party login providers (e.g. Google/Apple) are never copied into the phone.
- **No hidden downloads & zero telemetry:** The mod JAR is ~100 KB, bundles no opaque binaries, sends no telemetry, and freezes the tab + pauses playback automatically whenever you put the phone away.
- **100% open source (MIT):** Every line of code is inspectable in this repository.

---

## Requirements

- **Minecraft:** `26.1`, `26.2`, `26.3`, or `26.4 / 26.4.1` (download the matching JAR)
- **Fabric Loader:** `0.18.4+` (`26.1`) / `0.20.1+` (`26.2 – 26.4.1`)
- **Fabric API:** matching your Minecraft version
- **Java:** `25+`
- **Browser:** Google Chrome (or another Chromium-based browser with H.264/AAC support)

---

## Setup & Sign-In

1. Place the mod JAR and **Fabric API** into your Minecraft `mods` folder.
2. Join a world and press **`F8`** (show phone) or **`F9`** (interactive screen).
3. On first launch, choose your Chrome executable using **Browse…** or paste the **Executable Path** from `chrome://version`, then click **Save and open**.
   - **Windows:** `C:\Program Files\Google\Chrome\Application\chrome.exe`
   - **Linux:** `/opt/google/chrome/chrome` or `/usr/bin/google-chrome-stable`
   - **macOS:** `/Applications/Google Chrome.app`
4. *(Optional)* To sign in to your TikTok account: open **`F9` → Sign in to TikTok**. Log in normally inside the opened Chrome window (QR code, email, phone, etc.) — within a couple of seconds the mod detects your session, closes the login window automatically, and loads your account in-game.
   - To log out and wipe local data at any time, open **`F9` → Clear session**.

---

## Controls

All keybinds can be customized in Minecraft's standard **Controls** menu:

| Key | Action |
| --- | --- |
| `F8` | Show / hide phone in left hand |
| `F9` | Open interactive phone screen (mouse, scroll, typing, settings) |
| `Mouse 4` / `Mouse 5` | Next / previous video |
| `P` | Play / pause |
| `M` | Mute / unmute |
| `K` | Like video |
| `Esc` | Close interactive screen and return to game |

Inside `F9`, you also have quick controls for **Sign in / Cancel sign-in**, **Clear session**, **Chrome path**, **Reload TikTok**, **Video decoder mode** (CPU by default or automatic/hardware), plus a side panel for **Volume**, **Hand size / position**, **Optical Stabilization** (on by default — keeps the phone steady even with View Bobbing enabled), and **Case Style** (`Graphite`, `Obsidian`, `Silver`, `Gold`, `Diamond`, `TikTok Neon`).

---

## Building from Source

This repository uses [Stonecutter](https://stonecutter.kikugie.dev/) to build all supported Minecraft versions from a single codebase:

```bash
# Build all versions (26.1, 26.2, 26.3, 26.4.1) into build/libs/
./gradlew buildAll

# Build a single version
./gradlew :26.3:build
```

The compiled JARs are placed in `build/libs/`. To run a development client: `./gradlew :26.3:runClient`.

---

## Credits

- **Author & Developer:** **jstn9**
- **Original Idea:** **Kelni**, **Peas4nt**

---

<details>
<summary><strong>Русская версия / Russian README</strong></summary>

### О моде

Лёгкий **клиентский** мод для Minecraft `26.1 – 26.4.1` (Fabric), добавляющий в левую руку смартфон с рабочим TikTok на базе локально установленного Chrome. Работает на **Windows**, **Linux** и **macOS**. Предметы игрока и состояние сервера не затрагиваются.

### Безопасность и приватность

Мод спроектирован максимально прозрачно и безопасно:

- **Не сканирует ваш компьютер:** мод никогда сам не ищет браузеры на диске или в реестре. При первом нажатии `F8`/`F9` вы вручную указываете исполняемый файл Chrome через системное окно выбора файла (или вставляете путь из `chrome://version`), и мод работает только с ним (`<каталог игры>/tiktokmod/chrome-profile` и `chrome-path.txt`).
- **Полная изоляция профиля:** телефон использует собственный изолированный профиль `tiktokmod/chrome-profile` (`rwx------` на Linux/macOS). Ваш основной профиль Chrome, закладки, история, пароли и cookies **никогда не читаются и не изменяются**.
- **Никаких открытых сетевых портов:** управление Chrome происходит строго по **анонимным системным каналам (pipe)** (`--remote-debugging-pipe` / наследуемые дескрипторы на Windows), без открытия портов вроде `localhost:9222` — другие программы на ПК не могут подключиться к сессии.
- **Белый список доменов и запрет загрузок:** внутри игрового телефона переходы ограничены доменом `tiktok.com`, сетевые ресурсы фильтруются по явному списку доменов TikTok/CDN (`TikTokSites.java`), расширения и синхронизация отключены, а скачивание файлов полностью заблокировано.
- **Безопасная автоматическая авторизация:** кнопка **«Войти в TikTok»** открывает обычное окно Chrome во временной папке `tiktokmod/login-profile`. После входа мод автоматически переносит **только cookies доменов TikTok** напрямую в памяти по локальному pipe (без записи на диск в открытом виде), сам закрывает окно входа и удаляет `login-profile`. Cookies сторонних сервисов (Google/Apple и др.) в игровой браузер не попадают.
- **Без скрытых загрузок и телеметрии:** размер мода ~100 КБ, открытый исходный код под лицензией MIT, а при скрытии телефона видео ставится на паузу и вкладка замораживается.

### Запуск и управление

1. Поместите нужный JAR мода под вашу версию игры и **Fabric API** в папку `mods` (нужны Minecraft `26.1 – 26.4.1`, Fabric Loader и Java `25+`).
2. В игре нажмите **`F8`** или **`F9`** и выберите `chrome.exe` / Chrome.
3. Для входа в аккаунт нажмите **`F9` → «Войти в TikTok»** и войдите в открывшемся окне — окно закроется само, а аккаунт сразу откроется в игре. Для очистки данных нажмите **`F9` → «Очистить сессию»**.

| Клавиша | Действие |
| --- | --- |
| `F8` | Показать / скрыть телефон |
| `F9` | Интерактивный режим (мышь, прокрутка, ввод текста, настройки) |
| `Mouse 4` / `Mouse 5` | Следующее / предыдущее видео |
| `P` / `M` / `K` | Пауза / звук / лайк |
| `Esc` | Вернуться к игре |

### Авторы

- **Разработка:** **jstn9**
- **Идея мода:** **Kelni**, **Peas4nt**

</details>

---

*Disclaimer: This is an independent, fan-made open-source mod licensed under the [MIT License](LICENSE.txt). Not an official Minecraft or TikTok product. Not approved by or associated with Mojang, Microsoft, or TikTok.*
