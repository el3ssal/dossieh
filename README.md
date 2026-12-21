# دوسيه Dossieh

مدير ملفات أندرويد خاناته تفتح فورًا، حتى على الموبايلات القديمة.
A fast Android file manager whose categories open instantly, even on old phones.

## الفكرة / Idea

خانات الصور والفيديو والصوت والمستندات والتطبيقات في مديري الملفات المعتادين
بطيئة لأنها تمسح الجهاز عند كل ضغطة. دوسيه يقرأ فهرس أندرويد نفسه
(MediaStore) بصفحات، فتفتح الخانة فورًا من غير مسح كامل.

Category screens (Images, Videos, Audio, Documents, Apps) in typical file
managers are slow because they rescan the device on every tap. Dossieh reads
Android's own index (MediaStore) with pagination, so a category opens
instantly with no full rescan.

## الحالة / Status

قيد البناء على دفعات صغيرة. القطعة الحالية: هيكل المشروع وCI يبني APK تجريبي.
الشاشة الرئيسية والخانات الحقيقية في القطعة التالية. لا إصدار بعد.

Under construction in small batches. Current piece: project scaffold and CI
building a debug APK. The home screen with real categories is next. No
release yet.

- Kotlin + Jetpack Compose, Android 6.0+ (minSdk 23), phone + tablet
- Arabic (default, RTL) + English; light / dark / AMOLED themes
- Fully offline: no INTERNET permission
- Publisher: Ahmed Elassal

## البناء / Build

يحتاج JDK 17 وAndroid SDK (platform 35). من جذر المشروع:

Requires JDK 17 and the Android SDK (platform 35). From the project root:

```sh
gradle :app:assembleDebug
```

الـAPK التجريبي يطلع في `app/build/outputs/apk/debug/app-debug.apk`،
وCI بيرفعه كـartifact باسم `dossieh-debug-apk` في كل تشغيل.

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`; CI also
uploads it as the `dossieh-debug-apk` artifact on every run.

## الترخيص / License

GPL-3.0 — see [LICENSE](LICENSE).
