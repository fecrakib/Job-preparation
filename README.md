# JobPrep

## GitHub থেকে APK
1. GitHub-এ একটি **Private** রিপোজিটরি বানান (app.keystore ভেতরে আছে)।
2. এই ফোল্ডারের ভেতরের সব ফাইল রিপোর রুটে দিন:
   `git init && git add . && git commit -m "JobPrep 1.2" && git branch -M main && git remote add origin <URL> && git push -u origin main`
3. Actions ট্যাব → APK → শেষ হলে Artifacts থেকে JobPrep-apk নামান।
4. ZIP খুলে APK ইনস্টল করুন (Unknown apps অনুমতি দিন)।

`.github/workflows/build.yml` লুকানো ফোল্ডারে আছে; আপলোডে যেন বাদ না পড়ে।

## বাংলা / স্ক্যান করা PDF
অফলাইন মোড: ফোনেই OCR (Tesseract), key লাগে না। কিছু প্রশ্ন হাতে ঠিক করতে হতে পারে।
AI মোড: AI সেটিংসে Gemini API key দিন (aistudio.google.com)। PDF-এর পাতা Google-এর কাছে যায়।
