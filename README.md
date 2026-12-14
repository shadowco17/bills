# Shadow Coin

**Know what's left over until payday.** Shadow Coin is a free Android app that subtracts your upcoming bills, grocery and gas budgets, and planned purchases from your balance, so you always know what you can actually spend.

<p align="center">
  <img src="docs/overview.png" width="200" alt="Overview: money left over until payday">
  <img src="docs/calendar.png" width="200" alt="Bill calendar with due dates and paydays">
  <img src="docs/trends.png" width="200" alt="Six-month spending trends">
</p>

## Download

**[⬇ Download the latest Shadow Coin APK](https://github.com/shadowco17/bills/releases/latest/download/BillTrack.apk)**

1. Open the link on your Android phone (Android 8 or newer).
2. Open the downloaded file and tap **Install**. If Android asks, allow installs from your browser.
3. Open Shadow Coin and follow the short setup, or look around with sample data first.

After that, Shadow Coin updates itself: it checks for new versions, downloads them in the background, and notifies you when one is ready to install.

## Features

- **Left over until payday**: your balance minus unpaid bills, budgets and planned buys, updated as you go.
- **Bills that fit real life**: monthly, every 2 weeks, weekly, every few months, one time, or "Pay in 4" style plans with a payment counter (2/4). Type this month's real amount when a bill changes.
- **Reminders** 7 days before, 3 days before, the day of, and if you're 7 days late, plus payday heads-ups. Bills added late still get a catch-up reminder.
- **Bill calendar** showing due dates and paydays by month.
- **Spending**: grocery and gas budgets, a shopping calculator with sales tax, gas prices by station, and planned purchases split across paydays.
- **Spending trends**: a 6-month chart of bills, groceries, gas and income.
- **Savings safety net**: if you'd be short before payday, cover it from savings and get a payback plan that never puts you under.
- **Automatic tracking (optional)**: read Chime alerts on your phone, or link a bank through SimpleFIN to pull your balance, mark bills paid and log purchases.
- **Home-screen widgets** for what's left over and what's due next.
- **Your look**: 7 theme colors or any color you pick, 7 app icon colors, or your own image.
- **App lock** with fingerprint, face or your phone PIN.
- **Backups**: back up and restore anytime, plus a weekly automatic backup to `Downloads/ShadowCoin`.

<p align="center">
  <img src="docs/savings.png" width="200" alt="Covering a shortfall from savings with a payback plan">
  <img src="docs/spending.png" width="200" alt="Grocery and gas budgets">
  <img src="docs/themes.png" width="200" alt="Theme colors and app icons">
</p>

## Privacy

Your data stays on your phone. There's no account and no ads, and nothing is sent anywhere except:
- update checks to GitHub,
- your bank, if you choose to link one through SimpleFIN,
- gas price lookups, if you add a Sam's Club station.

Chime alerts are read on the phone and never leave it.

## Support

Shadow Coin is free. If it helps you, you can [buy me a coffee](https://ko-fi.com/shadow70945).

Found a bug or have an idea? [Open an issue](https://github.com/shadowco17/bills/issues).

---

### For developers

The app is a single web page (`BillTrack/app/src/main/assets/index.html`) inside a small Android wrapper (`BillTrack/app/src/main/java`). Every push to `main` builds a signed release APK with GitHub Actions and publishes it as a new release; pushes to other branches only build. The signing key comes from the `KEYSTORE_B64` Actions secret and isn't stored in the repo.
