# Mader Steps

A simple pedometer for Android. It uses the phone's built-in step counter chip, so it keeps counting in the background with almost no battery use.

## Install

1. Open the **Releases** section of this repo on your phone and download the newest `MaderSteps.apk`.
2. Open it and allow your browser to install apps if Android asks.
3. Open **Mader Steps** and tap **Allow** for "Physical activity" and notifications.
4. Optional: tap **Allow** on the battery card so the notification and widget stay current.
5. Add the widget: long-press your home screen, tap **Widgets**, find **Mader Steps**.

Every push to `main` builds a new APK automatically (GitHub Actions). Installing a newer APK keeps your step history.

## Features

- Progress ring toward your daily goal (default 6,000), gold when you hit it, green second lap beyond it
- Distance and calories estimated from your height and weight (miles or km)
- Current and best streaks of days you hit your goal
- Last 7 days bar chart with your goal line
- Month calendar: green = goal met, shaded = partial; tap a day for its numbers
- Live step count in the notification shade, plus a "Goal reached!" alert
- Home screen widget with today's steps, progress bar, distance, calories and streak
- Settings: daily goal, height, weight, miles/km

Note: steps start counting from the moment you install. Steps taken before install can't be recovered.
