# Clypzo Push Notification (FCM) — Firebase সেটআপ

অ্যাপে push notification-এর সব কোড তৈরি (v3.5)। এখন শুধু Firebase প্রজেক্ট
বানিয়ে `google-services.json` ফাইলটা রিপোতে বসালেই পরের build থেকে
notification চালু হয়ে যাবে — আর কোনো কোড বদলাতে হবে না।

ফাইলটা না থাকা পর্যন্ত অ্যাপ আগের মতোই চলবে: permission চাইবে না,
crash করবে না, build-ও green থাকবে।

## Md.-কে যা করতে হবে (একবারই, ~৫ মিনিট)

1. https://console.firebase.google.com — নিজের Google account দিয়ে login।
2. **Add project** → নাম দিন `Clypzo` → Continue।
   Google Analytics চাইলে **off** রাখতে পারেন (দরকার নেই) → Create project।
3. প্রজেক্ট খুললে Android আইকনে ক্লিক করুন (**Add app → Android**)।
4. **Android package name**-এ হুবহু লিখুন: `com.clypzo.app`
   App nickname (optional): `Clypzo`। SHA-1 লাগবে না (FCM-এর জন্য দরকার নেই)।
5. **Register app** → **Download google-services.json**।
6. ডাউনলোড করা ফাইলটা এই রিপোতে **`app/google-services.json`** পথে
   commit করুন (GitHub-এ `app` ফোল্ডারে গিয়ে Add file → Upload files)।
   - এই ফাইলটা **secret না** — public রিপোতে commit করা নিরাপদ, এবং
     Actions build-এর জন্য commit করতেই হবে।
   - ফাইলের নাম হুবহু `google-services.json` হতে হবে, `app/` ফোল্ডারের
     ভিতরে (রিপোর root-এ না)। পাশে থাকা `google-services.json.example`
     শুধু নমুনা, ওটা দিয়ে কাজ হবে না।
7. বাকি Firebase wizard-এর ধাপগুলো (SDK যোগ করা ইত্যাদি) **skip** করুন —
   সেগুলো কোডে আগেই করা আছে। **Continue to console**।
8. ফাইল commit হলেই Actions-এ নতুন build চলবে। সেই APK ফোনে install
   করলে প্রথমবার notification permission চাইবে — **Allow** করুন।

## Backend-এর জন্য (server key — এটা SECRET)

Backend থেকে push পাঠাতে Firebase **service account private key** লাগবে:

1. Firebase Console → ⚙️ **Project settings** → **Service accounts** ট্যাব।
2. **Generate new private key** → JSON ফাইল ডাউনলোড হবে।
3. এই ফাইলটা **কখনোই** GitHub রিপোতে বা chat-এ দেবেন না। Backend-এর
   Railway Variables-এ secret হিসেবে রাখতে হবে (backend slice-এর কাজ)।

## অ্যাপ যা করে (contract)

- Token register: `POST /api/v1/notifications/fcm/register`
  body: `{ "token": "...", "deviceId": "...", "platform": "android" }`
  (`deviceId` app ping-এর একই anonymous id। Backend 2xx না দেওয়া পর্যন্ত
  প্রতি launch-এ আবার পাঠায়, তাই endpoint পরে live হলেও চলবে।)
- Backend push পাঠাবে এভাবে:
  - notification: `{ title, body }`
  - data: `{ slug, type, season, episode }`
    (`type` = movies / series / anime / drama; season/episode শুধু
    episode push-এ, string হিসেবে)
- Notification-এ tap করলে ওই title-এর watch page খুলে ওই episode
  (movie হলে movie-টাই) play শুরু হবে। শুধু slug দিলে watch page খুলবে।
- Channel: `new_releases` ("New episodes & movies")।
