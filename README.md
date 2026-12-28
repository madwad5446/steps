# Mader Steps

A simple pedometer for Android. It uses the phone's built-in step counter chip, so it keeps counting in the background with almost no battery use.

## Install

1. Open the **Releases** section of this repo on your phone and download the newest `MaderSteps.apk`.
2. Open it and allow your browser to install apps if Android asks.
3. Open **Mader Steps** and tap **Allow** for "Physical activity" and notifications.
4. Optional: tap **Allow** on the battery card so the widget stays current while the app is closed.
5. Add the widget: long-press your home screen, tap **Widgets**, find **Mader Steps**.

Every push to `main` builds a new APK automatically (GitHub Actions). Installing a newer APK keeps your step history.

## Features

- Progress ring toward your daily goal (default 6,000), gold when you hit it, green second lap beyond it
- Distance and calories estimated from your height and weight (miles or km)
- Current and best streaks of days you hit your goal
- Last 7 days bar chart with your goal line
- Month calendar: green = goal met, shaded = partial; tap a day for its numbers
- No always-on notification: steps are counted by the phone's step chip and read every ~15 minutes in the background (live while the app is open), plus a "Goal reached!" alert
- Home screen widget with today's steps, progress bar, distance, calories and streak
- Settings: daily goal, height, weight, miles/km

## Fit Journey

Installing Mader Steps also adds a **Fit Journey** icon. It opens your Fit Journey site inside the app so it can:

- pull your step counts into Fit Journey (steps calendar, step goal, step awards)
- power the **Fit Journey today** home screen widget: steps, calories left, protein, water, supplements and today's workout
- take quick taps from the widget (+8 oz water, supplements taken) and add them to Fit Journey

The first time you open it, pick which Fit Journey is yours. Change it later in Mader Steps settings.

Moving your data: in the Chrome version of Fit Journey go to Settings > Backup, then in the app version go to Settings > Restore and pick that file. The app version saves backups to your Downloads folder.

Widget size: drag the widget's edges. A short widget shows one line of icons (tap 💧 or 💊 to log). Taller widgets show rows with progress bars and quick buttons. Choose which rows appear in Fit Journey > Settings > Home screen widget.

Note: steps start counting from the moment you install. Steps taken before install can't be recovered.
