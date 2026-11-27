# Qlenza + Qlenza Partner — one connected system

Both apps share one backend: Firebase project **`qlenza-a9168`**. A customer books in the Qlenza app,
the booking lands in Firestore, every online professional in the Qlenza Partner app gets it as a live
offer, the first to accept gets the job, and each step they take appears live on the customer's screen.

```
Qlenza (customer)                Firestore: bookings/{id}                 Qlenza Partner
─────────────────                ────────────────────────                 ──────────────
Book service  ──── publish() ──▶ status: searching  ──── live offer ────▶ Accept (transaction)
                                 status: assigned, partnerName/Phone ◀─── 
"Sunita is on the way" ◀─ watch  status: on_the_way, partnerLat/Lng  ◀─── streams position
"Share code 4821"      ◀─        status: arrived                     ◀─── I've arrived
                                 status: in_progress                 ◀─── customer's code verified
"Completed"            ◀─        status: completed                   ◀─── Complete job
Cancel ─────────── cancel() ───▶ status: cancelled  ──── listener ──────▶ "Customer cancelled"
```

## 1. Firebase console (project owner, about 10 minutes)

1. **Register the partner app.** Project settings → *Your apps* → *Add app* → Android →
   package name `com.qleza.partner` → download `google-services.json` and send it to me.
   *(The current partner APK borrows the customer app's Firebase config so you can try it today.
   This works if the API key has no Android-app restriction. If the app shows "API key does not
   allow this app", this step fixes it.)*
2. **Enable partner sign-in.** Authentication → Sign-in method → enable **Anonymous**.
   (For production, switch partners to Phone sign-in like the customer app.)
3. **Publish the rules.** Firestore Database → Rules → paste `customer-app-bridge/firestore.rules`
   → Publish. They keep each customer's `users/{uid}` document private, exactly as today.

## 2. Customer app changes (com.da.qlenza)

Copy `customer-app-bridge/PartnerDispatch.kt` into the app, then:

| Where | Change |
|---|---|
| `Booking` data class | add `val remoteId: String? = null`; save/load it in `DataKt.toJson` / `bookingFromJson` |
| Where a booking is confirmed (AppViewModel) | instead of picking a random `proName`, call `PartnerDispatch.publish(booking, name, phone)` and store the returned id in `remoteId` |
| Live booking card / `LivePill` / tracking map | `PartnerDispatch.watch(remoteId) { a -> … }` and show `a.statusText`, `a.partnerName`, `a.partnerPosition`, `a.otp` instead of the clock-based `phase()` / `proPosition()` |
| Cancel booking | also call `PartnerDispatch.cancel(remoteId)` |
| (optional) Home | `watchOnlinePartners` to show "3 professionals online near you" |

Keep the existing clock-based behaviour as a fallback when `remoteId == null`, so old bookings still display.

## 3. Shared Firestore schema

### `bookings/{id}`
| Field | Type | Written by |
|---|---|---|
| customerUid, customerName, customerPhone | string | customer |
| localBookingId, serviceId | number | customer |
| serviceName | string | customer |
| minutes, price | number | customer |
| address { label, address, details, lat, lng } | map | customer |
| scheduledAt | number (ms) or null | customer |
| otp | string (4 digits) | customer — shown to customer, verified by partner |
| status | `searching` → `assigned` → `on_the_way` → `arrived` → `in_progress` → `completed` / `cancelled` | both |
| partnerId, partnerName, partnerPhone, partnerRating | string / number | partner (on accept) |
| partnerLat, partnerLng, etaMin | number | partner (live) |
| extraMinutes | number | partner |
| createdAt, acceptedAt, arrivedAt, startedAt, completedAt, updatedAt | timestamp | both |
| source | `customer-app` or `partner-test` | — |

### `partners/{uid}`
name, phone, skills[], rating, online, hub, lat, lng, updatedAt — written by the partner app when a
professional finishes onboarding and whenever they go online/offline.

## 4. Demo script (two phones)

1. Phone A: Qlenza Partner → finish onboarding → **Go online**. Home shows *Live • connected to Qlenza*.
2. Phone B: Qlenza (updated customer app) → book any service.
3. Phone A rings with the offer (tagged *Qlenza customer*) → **Accept**.
4. Phone B shows the professional's name and their moving position.
5. Phone A → *I've arrived* → enter the code shown on Phone B → checklist → *Complete job*.
6. Phone B shows *Completed*.

**One phone, before the customer app is updated:** in the partner app tap
*Simulate a customer booking* on Home. It writes a booking exactly like the customer app will,
so you can watch the whole flow and see the documents change in the Firebase console.
