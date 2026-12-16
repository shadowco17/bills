# Shadow Coin: Google Play listing

Everything to paste into Play Console. The paid developer account is still pending.

## App details

- **App name** (30 max): `Shadow Coin: Bills & Budget`
- **Category:** Finance
- **Price:** Free, no ads, no in-app purchases
- **Contact email:** your email (required by Google)
- **Privacy policy URL:** `https://shadowco17.github.io/bills/privacy.html`

## Short description (80 max)

```
See what's left until payday after bills, groceries and gas. Private, no ads.
```

## Full description (4000 max)

```
Shadow Coin shows you one number that matters: what's left over until payday after your bills and budgets.

TRACK YOUR BILLS
• Monthly, weekly, every 2 weeks, every few months or one-time bills
• Payment counters for buy-now-pay-later plans (like 2/4 paid)
• Reminders 7 days and 3 days before a bill is due, on the due day, and if you're late
• A bill calendar with due dates and paydays

KNOW BEFORE YOU SPEND
• Balance projection to your next payday
• "Can I afford it?" check before a purchase
• Plan bigger purchases and split them across paydays
• Cover a short week from savings with a payback plan

GROCERIES AND GAS
• Grocery calculator with your state's sales tax and a running total
• Barcode scanning to add items fast
• Gas tracker that works out gallons from what you paid

AUTOMATIC LOGGING
• Reads your bank's purchase alerts (like Chime) on your phone to log spending, bill payments and deposits for you
• Optional bank link through SimpleFIN Bridge

SEE YOUR TRENDS
• Month-over-month comparisons and a 6-month chart of bills, groceries, gas and income

PRIVATE BY DESIGN
• No account and no sign-up
• Your data stays on your phone
• No ads, and your data is never sold
• Fingerprint or PIN lock
• Backup and restore, plus a weekly automatic backup

MAKE IT YOURS
• Pick your theme color and app icon color
• Home screen widgets
```

## Graphics checklist

- [ ] App icon 512×512 PNG (teal "S" coin)
- [ ] Feature graphic 1024×500 (black and teal, logo + "What's left until payday")
- [ ] 2–8 phone screenshots. The ones in `docs/` (overview, calendar, savings, spending, themes, trends) work if they're 1080 px wide or more.

## Content rating questionnaire

- Category: Utility / Productivity
- No violence, sexual content, gambling, user-to-user chat or location sharing. Expected rating: Everyone.

## Target audience

- 18 and over (finance app, not designed for children)

## Data safety form

| Question | Answer |
|---|---|
| Does the app collect or share user data? | No personal data is collected or shared |
| Financial info (balances, purchases) | Processed on device only, not collected |
| Data encrypted in transit | Yes (all connections use HTTPS) |
| Can users request deletion? | Yes (uninstall or clear storage; nothing is held by the developer) |
| Anonymous user count | Not personal data: a plain file download with no identifiers, can be turned off |

## Permission declarations Google may ask about

- **Notification access:** "Reads purchase and balance alerts from the user's banking app, on device only, to log spending and bill payments automatically. If the user turns on a separate switch, also reads new-bill alerts from other apps and company text numbers to update bill amounts. The user turns it on themselves and can turn it off at any time."
- **Notifications:** bill due-date and payday reminders.
- The Play version doesn't include the self-updater or the install-packages permission.

## Closed test plan (needed before going public)

1. Pay the $25 and create the app in Play Console.
2. Upload `ShadowCoin-play.aab` to the **Closed testing** track. (Internal testing doesn't count toward the requirement.)
3. Add 12+ testers' Gmail addresses (aim for 15–20 in case some drop out) and send them the opt-in link.
4. Keep them opted in for 14 days in a row. Avoid uploading new builds during the test.
5. Apply for production access and answer Google's questions about the test.
