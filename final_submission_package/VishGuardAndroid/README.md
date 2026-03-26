# VishGuardAndroid

Android MVP for correlating risky call intelligence with OTP/reset/login notification events.

## Stack
- Kotlin + Jetpack Compose
- Min SDK 29
- NotificationListenerService
- In-memory incident store + deterministic rule engine

## What it does
- Dashboard shows:
  - Current Call Risk (0-100)
  - Current ATO Risk (0-100)
  - Status badge: Low/Medium/High/Critical
- Captured speech text (latest transcript from laptop mic analysis)
- Timeline screen with all incident events
- Notification access instructions screen
- Full-screen warning activity for `High`/`Critical`
- Strict auto-sync mode (no copy/paste on dashboard):
  - Detects active call state
  - Starts laptop live mic session (`/start_live_mic`) on call start
  - Polls latest intelligence continuously during call
  - Stops laptop live session (`/stop_live_mic`) on call end

## JSON import format
Paste JSON like:
```json
{
  "call_risk": 0.92,
  "scam_type": "bank otp theft",
  "red_flags": ["asks_for_otp", "requests_personal_info"],
  "pressure_tactics": ["urgency", "authority"],
  "pressure_score": 0.75,
  "summary": "Caller asks for OTP and pressures immediate action",
  "timestamp": 1739800000000
}
```

`call_risk` supports either `0..1` or `0..100`.

## Correlation logic (deterministic)
- Start score = 0
- If `call_risk >= 20` -> +50 (demo-tuned threshold)
- If OTP event within 10 minutes of last call intel -> +30
- If RESET/LOGIN alert within 30 minutes of last call intel -> +20
- If call duration >= 60 seconds -> +20
- If caller is unknown -> +10
- Cap at 100

Status:
- 0-39 Low
- 40-69 Medium
- 70-89 High
- 90-100 Critical

## Notification detection rules
Listener detects:
- `OTP_EVENT`: contains `OTP`, `one-time`, `verification code`, `code is`
- `RESET_EVENT`: contains `password reset`, `reset your password`
- `LOGIN_ALERT_EVENT`: contains `new sign-in`, `new login`, `security alert`, `unusual activity`

Android 15+ note:
- OTP digits may be redacted (`Sensitive notification content hidden`).
- App still functions even when full content is hidden.

## Build and run
1. Open `/Users/dhanushmarreddi/Desktop/SPAM_call/VishGuardAndroid` in Android Studio.
2. Let Gradle sync.
3. Run app on Pixel 7.

## Fully automated laptop -> phone flow
1. Ensure laptop and phone are on same Wi-Fi.
2. On laptop run:
```bash
cd /Users/dhanushmarreddi/Desktop/SPAM_call/vishguard-laptop
source .venv/bin/activate
python main.py --serve --host 0.0.0.0 --port 8000
```
3. In app open `Automation Settings`.
4. Set laptop URL, e.g. `http://192.168.1.50:8000`.
5. Set `Mic Capture Seconds` (default 45, allowed 45-60).
6. Tap `Save Settings`.
7. Tap `Enable Auto-sync`.
8. When a call becomes active, app starts continuous live analysis and keeps importing updates during the call.

## Enable Notification Access
1. In app: tap `Enable Notification Access`.
2. Tap `Open Notification Access Settings`.
3. Enable access for `VishGuard`.

## Reliable demo flow (strict autopilot)
1. Start laptop API.
2. Configure laptop URL once in `Automation Settings` and enable auto-sync.
3. Enable notification access.
4. Start or answer a call on speaker near laptop mic.
5. App auto-imports call intelligence and displays captured speech on dashboard.
6. OTP/reset/login notifications escalate risk and trigger warning UI.
7. Show timeline.

## Known limitations
- Does not capture telephony call audio directly (intentional for reliability).
- Notification content can be redacted by OS/app policy.
- Warning activity launch from background can be constrained by Android behavior on some OEM builds.
- Auto call-state detection requires granting `READ_PHONE_STATE`.
