# Changelog

All notable changes to this project are listed here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Fixed (regressions from the 30 November update)
- **Jarvis speaks again when Kokoro can't.** If Kokoro failed to load once (usually a moment of low memory while the on-device model was loaded), it stayed off until the app restarted, and in Offline mode replies were then not spoken at all. Kokoro is now tried again after a minute, a sentence it fails to say is spoken by Android's voice instead of being skipped, and Offline mode uses Android's voice when Kokoro isn't available. Harmless answers to commands that work on the lock screen (the time, volume, flashlight) are spoken again while the phone is locked; anything that may be private still waits for an unlock.
- **Answers stay in English.** The chat prompt told the model to reply "in the user's language, including Hindi or Hinglish", and the phone-control model had no language rule at all, so a Hindi word in a request, a memory or on the screen (Hindi video titles, say) could switch the answer to Hindi. Every request now says to answer in English; Hindi mode still only changes how Jarvis listens. When Google's recognizer is used for English it is asked for English by name instead of the phone's language, Android's voice reads replies with an English voice, and the spoken language changes only on an explicit request such as "Hindi mode" or "speak in English", not on a stray "Hindi mein".
- **Jarvis waits until you have finished speaking.** "Open YouTube" was run 0.8 seconds after you paused, so "Open YouTube, search for a CCNA course and open the first video" stopped after the first two words. Opening an app now waits for the normal end of speech, which is 2 seconds instead of 1.3 (offline and Google recognition alike), a sentence that stops on "and", "then", "for", "aur" and similar waits 3.5 seconds, and one request can last 30 seconds instead of 20. Short commands no longer finish early either: the speech model writes out a trailing "and" late, so "turn on the flashlight ... and set a timer" was cut off after a 1-second pause. Checked with the real wake word, speech and Kokoro models on synthetic speech: with the old code "Open YouTube ... search for a CCNA one course ... and open the first video" became the task "Open YouTube", now it is heard whole.
- **Requests with several steps are done as one task, and follow-ups continue it.** "Open YouTube, search for a CCNA course and open the first video" now goes to phone control as a whole, which does the steps in order (a comma, "and", "then", "aur" or "phir" separates steps; "open YouTube and play X" is still done directly). A follow-up such as "search for a CCNA 1 course" while YouTube is open searches YouTube instead of Google, and in another app Jarvis has just opened, phone control searches inside that app. "Open the first video" is no longer mistaken for an app name. The conversation that follow-ups rely on is no longer wiped when the screen turns off, holds the last six exchanges instead of three, and phone control is told to carry on from the current screen when a request continues the last one. The screen stays on while phone control works, so a long task no longer stops when the screen times out and locks. Follow-ups without the wake word also work with Google's recognizer, not only offline recognition.
- **Phone control can act again, and only reports success it has seen.** The 26 November security changes let phone control tap only a handful of labels such as "Search" and "Back"; every other tap (a video, a search result, a menu item) waited up to 30 seconds for you to tap it yourself, and pressing Enter in a search box ended the task. It could open YouTube but not search or play anything. Ordinary taps work again (including rows whose text isn't itself clickable), Enter is pressed in search boxes, and lists that only respond to a finger are scrolled with a swipe. Send, Call, Pay, Delete and similar buttons still need a spoken yes first while **Ask before calls and messages** is on, as before that update; Enter in a chat box is treated the same way. Screens with many views, such as the YouTube feed, were withheld as "private"; now only a window with a password field is. When the model asks for several actions at once (Gemini often does) the first is done instead of all being refused, and an answer that never confirms the task finished is reported as not done rather than as success.
- **Gemini works again with the key you already added, and picks its own model.** Models saved before the 26 November update lost their API key when loaded (and keys from the first settings screen were dropped when moved to the model list), so Jarvis answered that it couldn't reach any model. Those keys are kept again; a key is still never sent to an address other than the one it was saved for. New Gemini models use the model **auto**: Jarvis asks Google which models your key can use and picks the newest stable Flash model. If a model you typed in has been retired by Google, Jarvis switches to a supported one instead of failing. Typing a model ID still chooses one yourself. The last six exchanges, not three, are sent to the model as context.
- **Gemini's voices.** Choose **Google Gemini** under **Settings > Voice** to have replies spoken by a Gemini voice (Charon by default; Kore, Puck, Fenrir and others by name). The key of a Gemini model you added is used automatically, and the speech model is picked for your key like the chat model. Kokoro and Android's voice remain available, and if Gemini doesn't answer within a few seconds the reply is spoken locally instead.

### Added
- **The app in Hindi.** Every screen (Home, Models, Settings, setup, memories, task history, the task island and the notification buttons) is translated. Jarvis follows the phone's language, and on Android 13 and newer it can be set per app in *Settings → Apps → Jarvis → Language*. What Jarvis says aloud stays in English, because the voice speaks English only. All interface text now lives in string resources, so other languages can be added without code changes.
- **Per-app tips.** The first time an app is in front during a task, the model gets a few short notes about how that app is laid out. WhatsApp, YouTube, Chrome, Gmail, Google Maps, Settings, Google Messages, Telegram, Spotify and the Play Store have built-in tips. Add your own in **Settings > About you > Tips for apps**, one per line as `App name: tip`. Your tips come before the built-in ones, and each app's tips are sent once per task.
- **Task history with step-by-step replay.** Open **Home > Task history**, choose a task, and step through what Jarvis did with **Previous** and **Next**. Steps are short descriptions of actions; screen text, typed text and spoken answers are not saved. The latest 100 tasks stay on the phone and can be deleted one at a time or all at once. Recording follows the **Remember what tasks I have done** setting. A task that was running when the app stopped is marked *Interrupted*.
- **Custom wake phrases.** Add an English phrase in **Settings > Listening > Wake phrase**; it is detected offline like "Hey Jarvis", which keeps working alongside it. Clear the field to go back to the default.
- **32-bit ARM and x86_64 builds.** Releases include an APK for each of `arm64-v8a`, `armeabi-v7a` and `x86_64`, plus a universal APK, each with the matching on-device model runtime.
- **Instant phone commands without the AI model**: open apps, back/home/recents, scroll, volume, flashlight, music controls, search, settings pages, camera, alarms and timers, time/date/battery, screenshot, lock, tap by label, type text. English, Hinglish and Hindi (Devanagari). Each action checks the result (app in front, volume level, torch state, music playing) before Jarvis says it worked. Anything it does not recognise still goes to the model as before.
- **Online / Offline / Automatic AI modes** (Settings > Assistant, or say "offline mode", "online mode", "automatic mode"). Automatic keeps short simple questions on the on-phone model and sends hard, current-events or Hindi questions to the cloud when the internet works. A provider that keeps failing is skipped for a while instead of waited on.
- **On-phone model server supervision**: Jarvis checks `llama-server` before using it, asks Termux to start it when it is down, never starts it twice, and falls back to a cloud model (or reports clearly) when it cannot. New `termux/` scripts restart the server after a crash or a hang and after a reboot.
- **Memory you control**: "when I say yt, open YouTube", "remember that I prefer short answers", "forget ...", "what do you remember". Stored on the phone only; view, edit and delete in Settings > Assistant > Memories. Cloud models see only answer-style notes unless you allow more.
- **Hindi / Hinglish commands** through Google's recognizer (Settings > Assistant, or say "Hindi mode").
- **Confirmation before Send / Call / Pay** is now enforced in code for phone control, not only requested in the prompt.
- Microphone recovery: if Android takes the microphone away or blocks it, Jarvis reopens it instead of staying deaf.
- Short commands finish as soon as you stop speaking instead of waiting for the full silence timeout.
- The on-phone model is warmed up the moment "Hey Jarvis" is heard, and the fixed part of its prompt is cacheable.
- Per-stage latency log (`JarvisLatency`, stage names and milliseconds only).

### Fixed (hearing "Hey Jarvis" at a normal volume)
- **"Hey Jarvis" no longer needs a raised voice.** Idle listening uses the phone's plain recognition microphone, which has no volume control of its own: a normal voice at arm's length arrives 20 to 30 dB quieter than the speech the wake word model was trained on. The app's own gain was meant to make up for that, but it took seconds to react and stopped at 8 times, so it did little for a phrase that lasts under a second. The new gain (`MicGain`) rests as high as the room's background noise allows, up to 32 times, so a quiet "Hey Jarvis" is lifted from its first sound, and it turns down at once when something loud arrives. The same gain feeds the command that follows.
- Measured with the real wake word model on 18 synthetic "Hey Jarvis" phrases in a quiet room: 17 instead of 13 heard at 1/20 volume, 17 instead of 11 at 1/40, 12 instead of 4 at 1/80, and no false alarms on 36 sound-alike phrases at any volume. Not yet confirmed on a phone or with a real voice.
- The background noise level is now learnt from the quietest moments only. Before, ordinary speech was counted as noise and raised it, which held the gain down.

### Changed (Kokoro voice speed)
- **No silence between the sentences of a streamed answer.** Each sentence used to be made only after the one before it had finished playing, so every sentence was followed by a silence as long as it took to make the next. Kokoro now makes speech on one thread and plays it on another, and the streamer tells it which sentence comes next, so that sentence is made while the current one plays. Measured with the real model on a desktop CPU where Kokoro is about as fast as its own speech, the wait before the second sentence fell from 2.7 s to 0.2 s.
- **Speech starts after the first clause, not the first sentence.** Text is cut into pieces (`SpeechChunks`): the first is at most 40 characters, cut at a comma where there is one. For a reply that opens with a long sentence, the first sound came after 2.0 s instead of 9.2 s in the same measurement.
- **Pieces are sized to the phone's speed** (`SpeechPacer`). Kokoro measures how long it takes to make speech on this phone, and a piece is only as long as can be made before the speech already waiting runs out. On a fast phone pieces grow to 150 characters; on a phone that makes speech slower than it plays they stay at 60 or fewer, so the pauses that can't be avoided are short and mostly fall at commas and full stops.
- **One thread per fast core** (between 2 and 4) instead of half of all cores. On phones with two fast cores and six slow ones, the two extra threads ran on slow cores and held the fast ones back. Not yet measured on a phone.
- On phones with 4 GB of memory or less, Kokoro makes pieces of at most 90 characters; its memory use grows with the length of a piece (about 440 MB at 150 characters, 400 MB at 100).
- Every utterance logs its time to first sound (`Kokoro: timing firstAudio=...`) and how fast speech was made. After a voice preview, Settings says so if Kokoro takes longer to make speech than to play it on this phone.

### Added (second round)
- **On-device model runtime built into the app**: `llama-server` ships inside the APK (built by GitHub Actions), runs as a supervised child process on `127.0.0.1:18080` behind a random API key, restarts after a crash or hang, and is stopped when idle or when Android is short of memory. The model downloads once (resumable, storage-checked, size/GGUF/SHA-256 verified). Termux is now optional.
- **Calling by contact name** with contact lookup (family words, Hindi names), "which one?" questions for ambiguous names, confirmation before dialling, and honest results.
- **Daily greeting** ("Hello sir, good morning. What's the task for today?") once per local day; no more "On it" before every request.
- **Streamed speech**: chat answers are spoken sentence by sentence while they are still being written.
- **Task manager**: a new command replaces the task in front (screen tasks never fight over the screen), instant commands run alongside, answers can go to the background, "cancel" never claims to undo something already done, double-heard commands run once.
- **"Open YouTube and play ..."** (search in the app, pick the first real video, confirm that sound starts) on a reusable app-action framework.
- **Understanding unclear speech**: Google's alternative transcriptions, "when I say X, I mean Y" corrections, sound-alike app names confirmed with "Did you mean ...?", app launching through the launcher activity, "not installed" detection.
- **Memory**: earlier tasks (last 100, local only, optional), secrets are never stored.
- Microphone: idle listening now uses the plain recognition source; the call-mode source with echo cancellation is used only while Jarvis speaks.

### Changed
- Phone control with the small on-phone model uses a shorter prompt, a shorter screen list and no screenshots; the date and your notes moved out of the system prompt so llama-server can cache it.
- Network clients are shared, local-server timeouts are short when it is down, and local requests ask llama.cpp to reuse its prompt cache.
- The voice model is kept for 10 minutes (was 2) and released at once when Android reports memory pressure.
- CI builds and uploads the APK before running tests and lint, so a failing check never hides an installable build.

- Talk over Jarvis to interrupt it, or say "stop". The microphone stays on while it speaks, using the phone's echo cancellation, and Jarvis tells its own voice apart from yours.
- Follow-ups without the wake word: after a reply Jarvis keeps listening for a few seconds and remembers the last few exchanges.
- "Hey Jarvis" during a task stops it and takes the new command.
- Cloud voices: OpenAI, ElevenLabs, Fish Audio and any OpenAI-compatible server, streamed so speech starts quickly, with automatic fallback to Kokoro or the phone's voice.
- Automatic gain for quiet voices (someone across the room).
- An iPhone-style Dynamic Island: expands into a card with the task and buttons, and its border moves with Jarvis's voice.

### Fixed
- Turning Jarvis off now stops the microphone, and Jarvis stays off until turned back on.
- Stopping Jarvis mid-sentence no longer leaves it stuck with the microphone muted.
- The island no longer covers the status bar and camera.

## [0.1.0] - 2026-10-15

First public release.

### Added
- "Hey Jarvis" wake word, offline speech recognition and the Kokoro voice, all on the device.
- An agent that controls the phone through the accessibility service: tap, type, scroll, swipe, open apps, screenshots, and asking the user questions.
- Support for Claude, OpenAI, LM Studio, Ollama, OpenRouter, Gemini, Groq and any OpenAI-compatible endpoint, with a primary model and automatic backups.
- A task island that shows progress and can stop the current task.
- A setup walkthrough, crash reports, and starting at boot.
