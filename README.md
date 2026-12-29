<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/Defang_logo.png">
  <img src="assets/Defang_logo_dark.png" width="72" alt="Defang logo — a fang shaped like the letter F">  
</picture>

# Defang

**Android launcher that adds friction to apps that exploit your attention.**

[![License: GPL v3](https://img.shields.io/github/license/Scandiking/Defang)](LICENSE)
[![GitHub release](https://img.shields.io/github/v/release/Scandiking/Defang)](https://github.com/Scandiking/Defang/releases)
[![F-Droid version](https://img.shields.io/f-droid/v/com.defang.launcher)](https://f-droid.org/packages/com.defang.launcher/)  
[![F-Droid downloads (all time)](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2FScandiking%2FDefang%2Fbadges%2Ffdroid-downloads.json)](https://github.com/Scandiking/Defang/blob/badges/fdroid-stats.json)

</div>

Social media apps are engineered to pull you in without asking. Defang puts a speed bump between you and the infinite mindless scroll: before any watched app opens, you wait out a short countdown, and decide if this is actually how you want to spend the next $n$ minutes. De-FAANG your phone use, regain your life.

<div align="center">

[<img src="F-Droid_Download.png" height="60" alt="Get it on F-Droid">](https://f-droid.org/packages/com.defang.launcher/)

</div>

## Help translate Defang - no coding skills needed
[![Oversettelsesstatus](https://hosted.weblate.org/widget/defang/open-graph.png)](https://hosted.weblate.org/engage/defang/)

If you want to see Defang in your language, please help by translating. You don't need to know how to code and there is no expectations of doing so-so much everyday, you do what you feel like, whenever. 

[![Oversettelsesstatus](https://hosted.weblate.org/widget/defang/multi-auto.svg)](https://hosted.weblate.org/engage/defang/)

## Star History

<a href="https://www.star-history.com/?repos=Scandiking%2FDefang&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=Scandiking/Defang&type=date&theme=dark&legend=top-left&sealed_token=9fx802d0ysRphzSmrOd-Jh6i7Rpb43gtiTBaJ-T6yCYvbkOdC8GdnR5SOSrjyqJV57ETUBhO9ayFsegZgNVhb9_pva_9ePruBsJ8GExq3nn4DKtu53_KT8WwTzKiV4XmHegORNqfhPSGh9nlpQ6IDlhgpjphKBzDY1CarFjxuQGJIWJnyxnIox2Z16_q" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=Scandiking/Defang&type=date&legend=top-left&sealed_token=9fx802d0ysRphzSmrOd-Jh6i7Rpb43gtiTBaJ-T6yCYvbkOdC8GdnR5SOSrjyqJV57ETUBhO9ayFsegZgNVhb9_pva_9ePruBsJ8GExq3nn4DKtu53_KT8WwTzKiV4XmHegORNqfhPSGh9nlpQ6IDlhgpjphKBzDY1CarFjxuQGJIWJnyxnIox2Z16_q" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=Scandiking/Defang&type=date&legend=top-left&sealed_token=9fx802d0ysRphzSmrOd-Jh6i7Rpb43gtiTBaJ-T6yCYvbkOdC8GdnR5SOSrjyqJV57ETUBhO9ayFsegZgNVhb9_pva_9ePruBsJ8GExq3nn4DKtu53_KT8WwTzKiV4XmHegORNqfhPSGh9nlpQ6IDlhgpjphKBzDY1CarFjxuQGJIWJnyxnIox2Z16_q" />
 </picture>
</a>

---

<details>
<summary><b>Table of contents</b></summary>

- [How it works](#how-it-works)
- [Screenshots](#screenshots)
- [Watched apps (defaults)](#watched-apps-defaults)
- [Tech stack](#tech-stack)
- [Project structure](#project-structure)
- [Roadmap](#roadmap)
- [Philosophy](#philosophy)
- [FAQ](#faq)
- [License](#license)

</details>

---

## How it works

| | |
|:---|:---|
| <img src="assets/blender/IntentGate.png" width="640" alt="Intent gate — a countdown ring overlays the feed before the app opens"> | **Intent gate**<br>When you open a watched app (Instagram, TikTok, YouTube, etc.), a full-screen overlay appears before the app opens. You read the tidbit about how they manipulate you and get on with better stuff to do or you wait out an $n$-second countdown before you can open it anyway. |
| <img src="assets/blender/SessionTimer.png" width="640" alt="Session timer — an hourglass running out next to the countdown HUD"> | **Session timer**<br>Once you're in the app, a small HUD counts down your session limit (default 15 min). When it hits zero, the app is automatically pushed to background. |
| <img src="assets/blender/EndCard.png" width="640" alt="End card — a card showing 23 minutes spent and a checked-off task, with a pencil beside it"> | **End card**<br>At session end you see how long you were in, a friction prompt to reflect. Then you are urged with a mini-task. The task is written this way to make it easy to actually follow through with. |
| <img src="assets/blender/Cooldown_Lock.png" width="640" alt="Cool-down — a padlock on the app icon, ringed by a clock face"> | **Cool-down lock**<br>After your session (or extension) ends, the app is locked for a cool-down period (default 30 min). The cue-reward-path runs on a loop you know. So this is to weaken the loop. |



---

## Screenshots

Screens follow your system theme — shown here in light and dark (switch global theme to see the opposite).

| Intent gate | Onboarding | Watched apps |
|:---:|:---:|:---:|
| <img src="assets/Screenshots/intent_gate.png" width="480" alt="Intent gate overlay with a straight slide-to-open track"> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/onboarding_dark.png"><img src="assets/Screenshots/onboarding.png" width="480" alt="Onboarding — first-run flow"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/watched_apps_dark.png"><img src="assets/Screenshots/watched_apps.png" width="480" alt="Watched apps picker"></picture> |

| Timings | Tidbit library | Cue loop |
|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/timer_adjustment_dark.png"><img src="assets/Screenshots/timer_adjustment.png" width="480" alt="Gate delay, session limit, and cool-down sliders"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/tidbit_library_dark.png"><img src="assets/Screenshots/tidbit_library.png" width="480" alt="Library of tidbits on attention engineering"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/cue_loop_dark.png"><img src="assets/Screenshots/cue_loop.png" width="480" alt="Cue loop — the open-gate-cooldown cycle"></picture> |

| Home — empty | Home — tidbit only | Home — clock and tidbit |
|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/home_empty_dark.png"><img src="assets/Screenshots/home_empty.png" width="480" alt="Empty home screen"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/home_tidbit_dark.png"><img src="assets/Screenshots/home_tidbit.png" width="480" alt="Home screen with only the tidbit of the day"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/home_clock_dark.png"><img src="assets/Screenshots/home_clock.png" width="480" alt="Home screen with clock, date, and tidbit"></picture> |

| Math unlock + personal line | Cool-down | App drawer |
|:---:|:---:|:---:|
| <img src="assets/Screenshots/gate_math_personal.png" width="480" alt="Math problem unlock with a personal line: This is what you spend 47 minutes a day on?"> | <img src="assets/Screenshots/cooldown.png" width="480" alt="Cool-down screen counting down until the app is available again"> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/drawer_dark.png"><img src="assets/Screenshots/drawer.png" width="480" alt="Alphabetical app drawer with search and letter index"></picture> |

| Settings | Unlock settings |
|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/settings_dark.png"><img src="assets/Screenshots/settings.png" width="480" alt="Settings overview"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="assets/Screenshots/settings_unlock_dark.png"><img src="assets/Screenshots/settings_unlock.png" width="480" alt="Math problem unlock, difficulty, and personal lines settings"></picture> |

---

## Watched apps (defaults)
There are set some defaults.

Instagram, Snapchat, TikTok, Reddit, X/Twitter, Facebook, YouTube, Tinder, Bumble, Hinge, OkCupid, Grindr, Badoo, Match, Happn, Meetic.

Some of you will use third-part clients or apps not in defaults. All defaults can therefore be changed in Settings → Watched apps. 

---

## Tech stack

- Kotlin + Jetpack Compose (launcher and settings UI)
- View-based overlays (intent gate, HUD, end card: run inside AccessibilityService, no Activity lifecycle)

> [!NOTE]  
> It runs in `AccessibilityService` so the watched app never leaves the foreground. The overlay floats on top of it instead of replacing it with a new screen. That means no relaunch needed to resume the app after unlock, and no back-stack/back-press escape route for the gate.

- Room (session and app config persistence)
- DataStore (onboarding state, daily extension tracking)
- Hilt (dependency injection)
- AccessibilityService (foreground app detection via `TYPE_WINDOW_STATE_CHANGED`)

---

## Project structure

```txt
Defang/
├── app/
│   ├── schemas/                              # Exported Room schemas (one JSON per DB version) — used by migration tests
│   └── src/
│       ├── main/
│       │   ├── kotlin/com/defang/launcher/   # see below
│       │   └── res/
│       │       ├── values/                   # Default (English) strings, tidbit/awareness arrays, theme
│       │       ├── values-nb/                # Norwegian, kept in sync with English in each PR
│       │       ├── values-de|fr|it|ja|…/     # Other translations, synced from Weblate
│       │       └── xml/                      # Accessibility service + widget config
│       └── test/                             # JVM/Robolectric tests (migrations, session recovery, usage report, …)
├── assets/                                   # Logo, README screenshots, Blender renders
├── docs/fdroid/                              # F-Droid build metadata
├── fastlane/metadata/                        # Store listing text and images (read by F-Droid)
└── .github/workflows/ci.yml                  # Build + unit/migration tests on every PR
```

```txt
app/src/main/kotlin/com/defang/launcher/
├── DefangApplication.kt
├── data/
│   ├── local/
│   │   ├── datastore/              # PreferencesDataStore — global settings and toggles
│   │   └── db/                     # DefangDatabase, migrations
│   │       ├── dao/                # Sessions, extensions, app config, folders, watched URLs, adaptive gate
│   │       └── entity/             # Room entities for the above
│   └── repository/                 # Repositories wrapping DAOs + DataStore
├── di/                             # Hilt modules (AppModule, ServiceModule)
├── domain/
│   ├── model/                      # AppConfig, AppTier, Session, WatchedUrl, RetentionLevel, …
│   └── usecase/                    # Open counts, extension status, personal usage, DnD check, content track
├── service/
│   ├── BootReceiver.kt             # Reschedules notification batch windows after reboot
│   ├── accessibility/              # DefangAccessibilityService — core event loop; SessionRecovery for stale sessions
│   ├── overlay/                    # OverlayManager + IntentGate, SessionTimer, EndCard, Cooldown overlays
│   ├── nfc/                        # NFC tag unlock
│   ├── qr/                         # QR/barcode unlock
│   └── notification/               # Notification listener, batching windows, summary delivery
├── ui/
│   ├── launcher/                   # Home screen, app drawer, folders, swipe shortcuts, search-only modes
│   ├── onboarding/                 # 5-screen first-run flow (what it is/isn't, the loop, small tasks, setup)
│   ├── settings/
│   │   ├── apptier/                # Per-app tier and limits
│   │   ├── awareness/              # Awareness library — every tidbit with its source, plus offline tasks
│   │   ├── sites/                  # Watched browser domains/paths, built-in adult list switch
│   │   ├── usage/                  # Weekly report, long-range trends, CSV export
│   │   └── workprofile/            # Work profile apps
│   ├── theme/                      # Compose colours, typography, theme
│   └── widget/                     # Home-screen usage widget
└── util/                           # Tidbit/prompt selection, personal tidbits, math problems,
                                    # browser URL extraction, grayscale, usage stats helpers,
                                    # gate permission policy (which prompts are needed)
```

---

## Roadmap

### Shipped

- Intent gate — countdown plus slide-to-open, with a single clear warning that reflects how heavily you've used watched apps today
- Session timer HUD, auto-backgrounding the app at the limit
- End card with once-per-day extension friction (written justification required)
- Cool-down lockout after each session
- Grayscale applied *before* the app is revealed, so the feed never flashes in colour
- Weekly usage report — running totals per day and per app
- NFC tag unlock — scan a registered tag instead of the slide; secure ID-rotating cards are rejected, with a slide-to-open fallback if the scanner is blocked
- Live app drawer — reflects installs and uninstalls instantly; long-press for App info or to uninstall
- QR/barcode and math-problem unlock, combinable with NFC and/or slide
- Work profile support — view and open apps from an Android work profile, with matching App info/Uninstall
- Search-only home screen, in two modes: no list (apps appear after 3 letters) or with the full list under the search
- Long-range usage trends (3/6/12 months), extension justifications, retention, CSV export
- Adaptive gate threshold (opt-in) — delay rises on frequent reopens, decays over time, capped and user-tunable
- Adjustable app drawer letter index size and x-offset
- Notification batching — watched-app notifications are cancelled and counted, then delivered as a calm summary instantly or at configured windows
- Home-screen usage widget — today's time per watched app vs its limit, tap-through to the weekly report
- Math unlock up to level 7 — three-digit numbers, division and operator precedence
- Swipe shortcuts — swipe left/right on home to open an app you pick, with no on-screen hint
- Watched sites — gate any domain or path in the browser (Chrome, Firefox and forks), with a 1-minute leash for adult sites
- Built-in adult site list with its own switch, on by default; turning it off asks first
- Plain launcher mode — no permission prompts when nothing is watched
- App drawer folders (opt-in)
- Long-press an app → "Hide or watch…" jumps straight to its row in App setup
- Personal lines (opt-in) — the gate, end card and cooldown sometimes state your own numbers: "_This_ is what you spend 43 minutes a day on?", computed on-device from `Room` data

### Planned / exploring

- Random check-ins: "Is this useful to you?", "Shouldn't you be doing the dishes?", etc.
- More languages — see [Translations](#translations)
- If you have ideas or experience shortcomings you'd like to see fixed, you can [create an `issue`](https://github.com/Scandiking/Defang/issues/new)

---

## Philosophy

These platforms were sold to us as a way to connect with people. That is not what they are anymore. Facebook, Instagram, TikTok, X — they are advertising machines that happen to show you other humans when it keeps you scrolling. The feed isn't ordered by what matters to you; it's ordered by whatever keeps your thumb moving long enough to serve the next ad. The product is your attention, and it is sold by the hour. Every year the connective part gets thinner and the extractive part gets thicker — the platform enshittifies, and you get less while giving more.

It's tempting to make this about "big tech". Delete the app, quit the platform, feel briefly clean. That anger is earned, but it's aimed at the symptom. A social app answers to whoever paid for it, and that money isn't allowed to just sit still — it loses value every year it isn't put to work growing, so it has to keep growing, and for an ad-funded app, growth means squeezing more attention out of you than last year. Quit the app winning that race today and another takes its place tomorrow, same tricks, different logo, because the pressure that built it never went away.

![Two parents watching TV. They're reclined and drinking soda from a long straw. Their child is developing, but their attention is not given to the child. The child does not seem to be cared for.](Defang_README_philosophy_illustration_2.png "Parents ignoring their child, attention to TV and devices")

The endpoint of that big tech design is the *Wall-E* future; "shapeless humans": people reclined in a chair, the screen an inch from their face, everything optimised and frictionless, nothing actually chosen, like a curated "Recommended" feed. Comfortable, shapeless, no longer steering. Frictionless is the point, for them, the Silicon Valley industry. Every pause they remove is another moment you spend inside the app instead of deciding whether you meant to be there at all.

None of that is a problem Defang or any app on your phone can fix, and it's not this project's place to prescribe how it should be fixed. What's in scope is narrower and more useful: the extractive design still has to route through your thumb and a moment of your attention, and that moment is a place friction can actually work - _for_ you!

>[!IMPORTANT] 
> Defang does not block apps outright. It does not _stop_ you from using apps like Facebook and Snapchat. That just makes you relapse. Instead, it puts back the one thing these apps spent billions removing: a single deliberate pause, enough to make the choice _conscious_ rather than automatic. This rewires your brain to use these apps deliberately, and then over time changes the habit of opening them the moment there's the smallest feeling of boredom. The friction is the feature.

---

## Translations

[![Translation status](https://hosted.weblate.org/widget/defang/multi-auto.svg)](https://hosted.weblate.org/engage/defang/)

Defang ships in English, Norwegian (Bokmål), German and Italian (German and Italian are partial; untranslated text shows in English). Other languages are crowdsourced on [Weblate](https://hosted.weblate.org/engage/defang/) — no Git or coding needed. Read [TRANSLATING.md](TRANSLATING.md) before starting; the awareness texts are tone-sensitive.

Remember there are two modules: `Defang/app` and `Defang/awareness.` The `app` is the interface, the buttons and the like. The `awareness` is the tidbits about how social media is manipulating you. The Weblate banner shows these modules as one at first in this README. Here is the status for `app` and `awareness` respectively.

App:  
<a href="https://hosted.weblate.org/engage/defang/"><img src="https://hosted.weblate.org/widget/defang/app/multi-auto.svg" alt="Translation status"></a>  
As you can see, there are quite a few languages regarding the interface.  

Awareness:  
<a href="https://hosted.weblate.org/engage/defang/"><img src="https://hosted.weblate.org/widget/defang/awareness/multi-auto.svg" alt="Translation status"></a>  
For the awareness tidbits, not so many. You're welcome to help translate!  

---

## FAQ

**Why is it called Defang?**
It's a play on [FAANG](https://en.wikipedia.org/wiki/Big_Tech#Acronyms), the tech giants that built their business on harvesting your attention. They've had their fangs in you for years. Defang uses the same behavioral mechanics they do, but for _your_ benefit instead of theirs. Bit by bit, the fangs come out. You're being de-FAANG-ed.

**Why not block watched apps outright?**  
Blocking outright doesn't touch the underlying brain-loop.  
In launchers that blocks the apps outright, once the craving peaks, the user switches back to their old launcher, and often binges to make up for the FOMO. The loop fires exactly as before, just delayed. "Neurons that fire together, wire together" (Löwel & Singer, 1992): every uninterrupted cue → app → reward pass reinforces the same wiring. Defang instead inserts a pause *inside* the loop, every time, so the association weakens with repetition. Delayed gratification substituting for instant gratification, until the habit itself changes rather than just its timing.

**Won't this be annoying at first?**  
Yes, and that's expected.  
The old cue → app → reward path has fired thousands of times already; a few days of friction won't outcompete that on its own. Habit-replacement research puts the adjustment window at weeks, not days, before a new response overtakes the old one (Lally et al., 2010: median 66 days to automaticity). The friction is meant to be felt. That's the interruption doing its job. It just front-loads discomfort that outright blocking defers into a bigger relapse later. 

**Does it get easier?**  
Yes.  
Every interrupted pass through the loop is a repetition for the new path and a missed repetition for the old one; "neurons that fire together, wire together" cuts both ways (Löwel & Singer, 1992). As the slower response gets reinforced and the old automatic one goes un-fired, the pull of the cue weakens on its own. No permanent willpower tax, just the initial weeks.

**Why does it look that way? So basic, ugly and dated?**  
Polished UI details such as rounded corners, color accents, ripple/motion feedback act as micro-rewards in their own right.  
There's a reason why you see it everywhere. The aesthetic-usability effect (Kurosu & Kashimura, 1995) shows attractive interfaces get perceived as more usable, and in practice, get used more. Habit-forming app design leans on exactly this: gloss and motion as a stream of tiny reward signals, independent of what the app actually does (Eyal, 2014). Defang strips it out on purpose. Flat surfaces, square buttons, no ripple animations, no transition animations so that the interface itself never becomes a reason to stay. The aim is a phone that reads as a utility, the way a rotary phone or a rolodex did, not an object worth holding for its own sake.

**Why is the home screen so barren?**  
Novelty and visual stimulation are dopaminergic triggers in their own right (Bunzeck & Düzel, 2006: _novel images alone activate the midbrain's reward circuitry, independent of any deliberate reward_).  
A busy, engaging home screen would be one more novelty cue competing for attention before you've even opened an app. Defang keeps the screen deliberately inert, a tidbit and nothing more, so the phone gives you no reason to linger with it.

**Why are there no hints on the app drawer?**  
Habits run on environmental cues, not conscious intent (Wood & Neal, 2007).  
A visible app-drawer affordance is exactly that kind of cue, priming the swipe-up before you've decided you want to. "Swipe up" has been the unlabeled convention since the dedicated drawer icon disappeared from stock Android; Defang doesn't reintroduce a cue that convention already retired.

**Why isn't the lock screen blacked out too?**  
Android doesn't allow it and not by oversight.  
The keyguard is a protected system surface owned by `SystemUI`; no public API lets a third-party app draw content above it or replace it while a secure lock (PIN/pattern/biometric) is active. That boundary was tightened deliberately: overlay windows sitting above sensitive system UI is a known attack surface for spoofing or capturing unlock input (Fratantonio et al., "Cloak & Dagger," 2017), so Android blocks exactly the kind of window Defang would need to cover the keyguard with a custom clock face. What Defang *can* do, and does, is apply grayscale as a display-level color filter rather than a window overlay; that operates beneath the compositor, on every pixel the screen emits, so it reaches the lock screen too without needing permission to draw on it.

> [!TIP]  
> You can get most of the way there yourself: in your lock screen settings, remove all widgets/shortcuts and set an all-black wallpaper. Combined with Defang's grayscale, that's as close to a blank lock screen as the OS permits any app, first- or third-party, to get you.

**Where are the settings?**  
Open the app drawer and tap **Defang** in the list (or search "def"). No gear icon, by design. You can rename the apps by pressing and holding it, if it is named something else than what you tend to search for. 

**Who maintains this project? Will it be abandoned when the developer hops onto the next passion project?**  
I, Scandiking, maintain this project. I have no plans to abandon it. I personally need Defang, especially considering I live in Bumfuck, Nowhere, Norway and social media has been my goto pastime since there is not much to do around here, so it is very useful to me personally. Helps free up time for applying for jobs. And also: Defang helps me free up time to work with Defang!

<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/Defang_logo.png">
  <img src="assets/Defang_logo_dark.png" width="72" alt="Defang logo — a fang shaped like the letter F">
</picture>

# Defang

</div>

## License

GPLv3
