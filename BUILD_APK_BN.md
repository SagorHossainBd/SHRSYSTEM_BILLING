# APK বানানোর নিয়ম
1. Android Studio ইনস্টল করুন (JDK 17 সাথেই থাকে)।
2. `SHRSYSTEM_Android` ফোল্ডার Open করুন, Gradle sync শেষ হতে দিন (internet লাগবে)। Gradle version চাইলে 8.9 দিন।
3. Build > Build Bundle(s) / APK(s) > Build APK(s)।
4. APK: `app/build/outputs/apk/debug/app-debug.apk`

এটা পরীক্ষার APK। গ্রাহকদের দেওয়ার আগে Build > Generate Signed Bundle / APK দিয়ে নিজের key-তে signed APK বানান; key ফাইল ও password নিরাপদে রাখুন।

দরকার: Android 10+, সার্ভারে step7 ও বৈধ HTTPS certificate।
