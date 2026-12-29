# كيف تتتبّع طلب في NetWatch؟

ابدأ من جهاز واحد. توقّع شو رح يصير قبل ما تفتح الكود، جرّب، وبعدين راجع الدالة المسؤولة. خطوات التشغيل والطلبات موجودة في [README](README.md).

## جلسة 5 · من أول طلب لحدّ الرد

**الجهاز سجّل حاله. وين راح الطلب؟** يستقبل [nginx](nginx/nginx.conf) اتصال HTTPS، ينهي TLS ويختار نسخة من الخدمة. بيمرّ الطلب على فلاتر الأمان، وبعدين بيوصل لـ [DeviceController](monitoring-service/src/main/java/edu/netwatch/controller/DeviceController.java). هون Spring بيقرأ الـ JSON وبيتأكد من شروط [Registration](monitoring-service/src/main/java/edu/netwatch/dto/Api.java). الدالة [register](monitoring-service/src/main/java/edu/netwatch/service/DeviceService.java#L44) بتولّد مفتاح عشوائي وبتحفظ بصمته. الرد الأول `201` معه المفتاح وعنوان الجهاز في `Location`. إذا كرّرت نفس المعرّف بيرجع `409` لأن المعرّف محجوز.

**ليش ما ببعت رقم الجهاز مع كل قياس؟** [DeviceKeyFilter](monitoring-service/src/main/java/edu/netwatch/security/DeviceKeyFilter.java#L44) بيحسب بصمة المفتاح الموجود في `X-Device-Key` وبيجيب هوية الجهاز من القاعدة. غياب المفتاح أو عدم تطابقه بيعطي `401` قبل الوصول للـ controller. جرّب تبعت قياس فاضي بلا مفتاح، وبعدها نفس القياس بمفتاح صحيح. توقّع `401` ثم `400` بسبب الحقول الناقصة.

## جلسة 6 · شو اللي بيتغيّر بقاعدة البيانات؟

**وصلت قراءة CPU تساوي 90 والذاكرة 86. كم تنبيه بيطلع؟** حسب [الإعدادات الافتراضية](monitoring-service/src/main/resources/application.yml) تنبيه واحد للذاكرة. [AlertRules](monitoring-service/src/main/java/edu/netwatch/service/AlertRules.java) بتقارن باستخدام `>`، وكل شرط مستقل. جرّب تغيّر الذاكرة لـ 85 وبعدين ارفع القيمتين فوق الحدّ. [المحاكي](device-simulator/src/main/java/edu/netwatch/Simulator.java) بيولّد النسب بين 0 و100، وكل جهاز عنده virtual thread وبيشارك البقية بنفس HttpClient.

**لو آخر قراءة بدفعة من 100 فيها خطأ؟** بيتحقق `@Valid` من الدفعة كلها قبل استدعاء [record](monitoring-service/src/main/java/edu/netwatch/service/DeviceService.java#L67). وإذا صار استثناء أثناء التخزين، المعاملة الواحدة بتتراجع عن القياسات والتنبيهات معاً. قارن عدّادي `measurements` و`openAlerts` قبل التجربة وبعدها.

**شو الفرق بين انقطاع الاتصال والإغلاق المقصود؟** كل رسالة صالحة بتحدّث `lastSeen`. [timeOut](monitoring-service/src/main/java/edu/netwatch/service/DeviceService.java#L85) بتفحص الأجهزة كل ثانية. بعد أكثر من 15 ثانية صمت، التحديث بيشترط أن الجهاز لسه ONLINE وآخر اتصال لسه أقدم من الحد. إذا تغيّر صف واحد بيصدر تنبيه OFFLINE. أمر الإغلاق بيحط الجهاز بحالة DISCONNECTED فبيخرج من شرط الفحص.

**ليش أول شخص بيقرّ بتنبيه بيربح؟** في [acknowledge](monitoring-service/src/main/java/edu/netwatch/service/OperatorService.java#L68) إذا التنبيه مغلق أصلاً، الرد `409`. لو شخصين قرؤوا نفس النسخة قبل الحفظ، [Version](monitoring-service/src/main/java/edu/netwatch/model/Activity.java#L28) بتدخل بشرط التحديث. أول كتابة بتغيّر رقم النسخة، والثانية ما بتلاقي صف مطابق. [Errors](monitoring-service/src/main/java/edu/netwatch/exception/Errors.java) بتحوّل التعارض لـ `409`. هون بتظهر فكرة TransferCheck عن منع ضياع التحديث.

**ليش الأوامر إلها حل مختلف؟** في خانة أمر نشط واحدة لكل جهاز. [reserve](monitoring-service/src/main/java/edu/netwatch/repository/DeviceRepository.java) بتحجزها بشرط تكون فاضية. إذا فشلت، بتتراجع المعاملة عن إضافة الأمر. الاستلام بيغيّر الحالة، لذلك استخدمنا POST. عند الإبلاغ، [transition](monitoring-service/src/main/java/edu/netwatch/repository/ActivityRepository.java) بتتحقق من رقم الأمر والجهاز والحالة السابقة بعملية UPDATE واحدة. التكرار بيعطي صفر صفوف، يعني `409`.

```text
ADMIN → PENDING → device claims → SENT → device reports → DONE / FAILED
```

## جلسة 7 · مين بيقدر يشوف الحدث؟

[LoginService](monitoring-service/src/main/java/edu/netwatch/service/LoginService.java) بيقرأ الحسابين من الإعدادات وبيحضّرهما بالذاكرة. بعد التحقق من كلمة المرور بيصدر JWT موقّع فيه اسم المستخدم وأدواره ووقت انتهاء الصلاحية. [SecurityConfig](monitoring-service/src/main/java/edu/netwatch/security/SecurityConfig.java) بتحوّل ADMIN إلى ROLE_ADMIN، وبتطبّق `hasRole("ADMIN")` على الحذف وإرسال الأوامر. جرّب إرسال أمر بحساب operator. الرد `403` لأن هوية الشخص معروفة وصلاحيته ما بتسمح بهالعملية.

مثل FeedCheck، لازم ينجح التحقق عند المصافحة قبل رد `101`. [EventSocket](monitoring-service/src/main/java/edu/netwatch/websocket/EventSocket.java#L34) بيستقبل الحدث بعد نجاح الـ commit عبر `@TransactionalEventListener`. إذا صار rollback ما بيظهر إشعار وهمي. كل المشغّلين والمديرين مسموح لهم يشوفوا كل الأجهزة، فمجموعة اتصالات واحدة بتكفي. منزامن الكتابة على كل اتصال ومنشيله لما يتسكر.

**ليش التوكن بيشتغل على النسختين والحدث ممكن ما يوصل؟** النسختان عندهما مفتاح التحقق نفسه، والإحصائيات مصدرها قاعدة مشتركة. اتصال WebSocket مفتوح مع عملية واحدة. إذا طلع الحدث بالعملية التانية، ما عندها هالاتصال. حلّان ممكنان هما تمرير الأحداث بين النسختين مباشرة أو حفظ سجل أحداث تقرؤه كل نسخة.

## جلسة 8 · كيف بتثبت الجواب؟

- [RequestTiming](monitoring-service/src/main/java/edu/netwatch/monitoring/RequestTiming.java) بيبدأ التوقيت قبل الـ controller وبيضيف الترويسة قبل كتابة JSON. [TimingAspect](monitoring-service/src/main/java/edu/netwatch/monitoring/TimingAspect.java) بيقيس دالة الخدمة باستخدام `proceed()` و`finally`. لهذا قياس الخدمة أصغر عادةً من زمن معالجة الطلب.
- [النتائج](README.md#verification) بتبيّن ليش 200 جهاز عملوا 280 طلب بالثانية. لكل جهاز قياس بالثانية وطلبان إضافيان كل خمس ثوانٍ. احسبها قبل ما تقرأ الجدول. شو بتفهم من ارتفاع p99 مع ثبات عدد الطلبات؟
- قارن [اختبار حدود التنبيه](monitoring-service/src/test/java/edu/netwatch/AlertRulesTest.java) و[اختبار HTTP](monitoring-service/src/test/java/edu/netwatch/ControllersTest.java) و[اختبار التكامل](monitoring-service/src/test/java/edu/netwatch/NetWatchTest.java). الأول Java فقط، الثاني بيستبدل خدمات الأجهزة والمشغّلين بـ mocks، والثالث بيشغّل Tomcat وH2 وبيختبر HTTP وWebSocket.

جرّب من داخل مجلد `monitoring-service`، وبدّلوا الأدوار بينكن. واحد يتوقّع النتيجة والتاني يشغّل الاختبار ويشرح سببها.

```sh
./mvnw -Dtest=AlertRulesTest test
./mvnw '-Dtest=NetWatchTest#concurrentUpdatesHaveOneWinner' test
./mvnw '-Dtest=NetWatchTest#silenceRaisesOneAlertButGoodbyeDoesNot' test
./mvnw '-Dtest=NetWatchTest#securedSocketPushesAllThreeEventsWithinOneSecond' test
```
