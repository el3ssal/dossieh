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

قيد البناء على دفعات صغيرة. اللي شغال دلوقتي: شاشة رئيسية بشريط تخزين
وخانات حقيقية (صور/فيديو/صوت/مستندات/تنزيلات/أخيرة) من فهرس MediaStore
بصفحات، شرح صلاحيات، ثيمات فاتح/داكن/AMOLED، عربي/إنجليزي حسب النظام
افتراضيًا. خانة التطبيقات والتصفح بالمسار والعمليات في الدفعات الجاية.
لا إصدار بعد.

Under construction in small batches. Working now: home screen with a real
storage bar and real categories (Images/Videos/Audio/Documents/Downloads/
Recent) from the MediaStore index with pagination, a permission explanation,
light/dark/AMOLED themes, Arabic/English following the system by default.
The Apps category, path browsing and file operations come in later batches.
No release yet.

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

## Host it yourself

Dossieh is free and open-source software under GPL-3.0. Anyone may host
and publish it on their own account (for example their own Google Play
developer account), with one condition: the original developer,
**Ahmed Elassal**, stays credited in the app's About page.

## Support

If Dossieh helps you, you can support its development through the
[Ko-fi](https://ko-fi.com/el3ssal) or the Sponsor button on this repository.
