// ignore: unused_import
import 'package:intl/intl.dart' as intl;

import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for Arabic (`ar`).
class AppLocalizationsAr extends AppLocalizations {
  AppLocalizationsAr([String locale = 'ar']) : super(locale);

  @override
  String get memoryShortRetention =>
      'تبقى الذكريات قصيرة المدى على هذا الجهاز دون انتهاء صلاحية تلقائي. اضغط مطولاً على أي عنصر لحذفه أو حدد عدة عناصر لحذفها.';

  @override
  String get memoryShortDeleteConfirm => 'حذف الذكريات قصيرة المدى؟';

  @override
  String get memoryShortDeleteScope =>
      'يحذف نهائياً العناصر المحددة قصيرة المدى وفهرس البحث الخاص بها فقط. يتم الاحتفاظ بسجل المحادثات والملاحظات السريعة الأصلية والذكريات طويلة المدى المستخلصة وسياق المحادثة الحالي.';

  @override
  String get memoryShortDeleteFailed =>
      'لم يكتمل الحذف. تم تحديث القائمة؛ حدد العناصر مرة أخرى وأعد المحاولة.';

  @override
  String get memoryShortDeleted => 'تم حذف الذكريات قصيرة المدى';

  @override
  String get appName => 'Omnibot';

  @override
  String get brandName => 'Omnibot';

  @override
  String get brandNameEnglish => 'Omnibot';

  @override
  String get commonLoading => 'جارٍ التحميل';

  @override
  String get homeDrawerSearchHint => 'بحث';

  @override
  String get homeDrawerClearSearch => 'مسح البحث';

  @override
  String get themeModeTitle => 'وضع المظهر';

  @override
  String get themeModeSubtitle =>
      'التبديل بين المظهر الفاتح أو الداكن أو مظهر النظام';

  @override
  String get themeModeLight => 'فاتح';

  @override
  String get themeModeDark => 'داكن';

  @override
  String get themeModeSystem => 'النظام';

  @override
  String get languageTitle => 'اللغة';

  @override
  String get languageSubtitle =>
      'اختر لغة عرض واجهة التطبيق وموجهات الوكيل ونصوص الأدوات';

  @override
  String get languageFollowSystem => 'النظام';

  @override
  String get languageZhHans => '简体中文';

  @override
  String get languageEnglish => 'English';

  @override
  String get languagePortugueseBr => 'Português (Brasil)';

  @override
  String get languageArabic => 'العربية';

  @override
  String get settingsTitle => 'الإعدادات';

  @override
  String get settingsSectionModelMemory => 'النماذج والذاكرة';

  @override
  String get settingsSectionServiceEnvironment => 'الخدمات والبيئة';

  @override
  String get settingsSectionExperienceAppearance => 'التجربة والمظهر';

  @override
  String get settingsSectionPermissionInfo => 'الأذونات والمعلومات';

  @override
  String get settingsModelProviderTitle => 'مزودو النماذج';

  @override
  String get settingsModelProviderSubtitle =>
      'إعداد نقاط نهاية النماذج ومفاتيح API وقوائم النماذج';

  @override
  String get settingsSceneModelTitle => 'إعداد نماذج المشاهد';

  @override
  String get settingsSceneModelSubtitle =>
      'ربط النماذج حسب المشهد واستخدام النموذج الافتراضي للمشاهد غير المرتبطة';

  @override
  String get settingsWorkspaceMemoryTitle => 'ذاكرة مساحة العمل';

  @override
  String get settingsWorkspaceMemoryLoading => 'جارٍ التحميل...';

  @override
  String get settingsWorkspaceMemoryEnabled =>
      'تم تفعيل ذاكرة مساحة العمل (البحث بالمتجهات متاح)';

  @override
  String get settingsWorkspaceMemoryLexical =>
      'استخدام ذاكرة مساحة العمل (البحث المعجمي حالياً)';

  @override
  String get settingsMcpToolsTitle => 'أدوات MCP';

  @override
  String get settingsMcpToolsSubtitle =>
      'إضافة خدمات MCP البعيدة وتفعيلها وإدارتها';

  @override
  String get settingsLocalServiceTitle => 'الخدمة المحلية';

  @override
  String get settingsLocalServiceSubtitle =>
      'الوصول إلى Omnibot MCP وWebChat عبر شبكتك المحلية';

  @override
  String get settingsAlpineTitle => 'بيئة الطرفية';

  @override
  String get settingsAlpineSubtitle =>
      'اختيار وإدارة نظام الطرفية المدمج Alpine أو Ubuntu';

  @override
  String get settingsHideRecentsTitle => 'الإخفاء من التطبيقات الحديثة';

  @override
  String get settingsHideRecentsSubtitle =>
      'إخفاء التطبيق من قائمة المهام الحديثة عند التفعيل';

  @override
  String get settingsRecentConversationsOnlyTitle =>
      'عرض محادثات آخر 7 أيام فقط';

  @override
  String get settingsRecentConversationsOnlySubtitle =>
      'أرشفة المحادثات التي لم تُحدَّث لأكثر من 7 أيام تلقائياً لتسريع الشريط الجانبي';

  @override
  String get settingsAlarmTitle => 'إعدادات المنبه';

  @override
  String get settingsAlarmSubtitle =>
      'إعداد نغمة الرنين الافتراضية أو ملف mp3 محلي أو رابط mp3';

  @override
  String get settingsAppearanceTitle => 'المظهر';

  @override
  String get settingsAppearanceSubtitle =>
      'إعداد وضع المظهر واللغة والخلفية المشتركة وحجم خط المحادثة ولون النص';

  @override
  String get settingsVibrationTitle => 'الاهتزاز التفاعلي';

  @override
  String get settingsVibrationSubtitle =>
      'استخدام الاهتزاز للإشارة إلى تقدم المهمة أثناء التنفيذ';

  @override
  String get settingsIndependentSendButtonTitle => 'زر إرسال مستقل';

  @override
  String get settingsIndependentSendButtonSubtitle =>
      'عند التفعيل، ينشئ مفتاح Enter سطراً جديداً؛ وعند التعطيل، يرسل الرسالة مباشرة';

  @override
  String get settingsHabitualHandTitle => 'اليد المفضلة';

  @override
  String get settingsHabitualHandSubtitle =>
      'يغيّر اتجاه السحب لقوائم سجل المحادثات';

  @override
  String get settingsHabitualHandLeft => 'اليسار';

  @override
  String get settingsHabitualHandRight => 'اليمين';

  @override
  String get settingsAboutTitle => 'حول Omnibot';

  @override
  String get settingsHideRecentsFailed =>
      'فشل تحديث خيار الإخفاء من التطبيقات الحديثة';

  @override
  String get settingsSaveFailed => 'فشل حفظ الإعدادات';

  @override
  String settingsMcpEnabledToast(Object endpoint) {
    return 'تم تفعيل MCP: $endpoint';
  }

  @override
  String get settingsMcpDisabledToast => 'تم تعطيل MCP';

  @override
  String get settingsMcpToggleFailed => 'فشل تبديل حالة MCP';

  @override
  String get settingsCopiedAddress => 'تم نسخ العنوان';

  @override
  String get settingsCopiedToken => 'تم نسخ الرمز';

  @override
  String get settingsTokenRefreshed => 'تم تحديث الرمز';

  @override
  String get settingsTokenRefreshFailed => 'فشل تحديث الرمز';

  @override
  String get settingsMcpLocalService => 'الخدمة المحلية';

  @override
  String get settingsWebUiFirstUse =>
      'بعد تنزيل واجهة الويب لأول مرة، يمكنك فتحها على الشبكة المحلية دون إنترنت.';

  @override
  String get settingsWebUiPreparing => 'جارٍ تجهيز واجهة الويب';

  @override
  String get settingsWebUiDownloading => 'جارٍ تنزيل واجهة الويب';

  @override
  String get settingsWebUiVerifying => 'جارٍ التحقق من واجهة الويب';

  @override
  String get settingsWebUiReady => 'واجهة الويب جاهزة';

  @override
  String get settingsWebUiOffline => 'متاحة على شبكتك المحلية دون إنترنت.';

  @override
  String get settingsWebUiFailed => 'تعذر تنزيل واجهة الويب أو التحقق منها';

  @override
  String get settingsWebUiRetryHint =>
      'تحقق من الاتصال ومساحة التخزين أو غيّر مصدر تنزيل حزمة التطبيق.';

  @override
  String get settingsWebUiPrevious => 'لا يزال الإصدار المحفوظ متاحًا.';

  @override
  String get settingsMcpAddress => 'العنوان';

  @override
  String get settingsMcpToken => 'الرمز';

  @override
  String get settingsNotGenerated => 'غير مُنشأ';

  @override
  String get settingsCopyAddress => 'نسخ العنوان';

  @override
  String get settingsCopyToken => 'نسخ الرمز';

  @override
  String get settingsRefreshToken => 'تحديث الرمز';

  @override
  String get settingsSetToken => 'تعيين الرمز';

  @override
  String get settingsTokenHint => 'أدخل رمزًا جديدًا';

  @override
  String get settingsTokenNotice =>
      'استخدم سلسلة عشوائية طويلة. ستحتاج الأجهزة إلى إعادة الاتصال بالرمز الجديد.';

  @override
  String get settingsTokenInvalid =>
      'استخدم أحرفًا إنجليزية أو أرقامًا أو ‎- . _ ~ + /‎، وعلامة = في النهاية فقط.';

  @override
  String get settingsTokenSaved => 'تم حفظ الرمز';

  @override
  String get dialogSave => 'حفظ';

  @override
  String get settingsShowToken => 'إظهار الرمز';

  @override
  String get settingsHideToken => 'إخفاء الرمز';

  @override
  String get settingsMcpSecurityNotice =>
      'استخدم خدمة MCP المحلية على نفس الشبكة المحلية باستخدام Authorization: Bearer <Token>، وتجنب كشف العنوان أو الرمز على الإنترنت العام.';

  @override
  String get settingsInstalledAppsPermissionFailed =>
      'فشل طلب إذن التطبيقات المثبتة';

  @override
  String get appearanceTitle => 'المظهر';

  @override
  String get appearanceAppIconTitle => 'أيقونة التطبيق';

  @override
  String get appearanceAppIconSubtitle =>
      'تغيير أيقونة المشغل ورسوم البداية والأيقونة داخل التطبيق معاً.';

  @override
  String get appearanceAppIconSparkle => 'بريق الذكاء الاصطناعي';

  @override
  String get appearanceAppIconDot => 'النقطة الحية';

  @override
  String get appearanceAppIconCursor => 'مؤشر الطرفية';

  @override
  String get appearanceAppIconWave => 'موجة الاستماع';

  @override
  String get appearanceAppIconOpen => 'الحلقة المفتوحة';

  @override
  String get appearanceAppIconClassic => 'الأذن الكلاسيكية';

  @override
  String get appearanceAppIconDefault => 'افتراضي';

  @override
  String get appearanceAppIconUpdateFailed =>
      'تعذر تغيير أيقونة التطبيق. حاول مرة أخرى.';

  @override
  String get appearanceAutoSaving => 'جارٍ حفظ التغييرات…';

  @override
  String get appearanceAutosaveHint => 'يتم حفظ التغييرات تلقائياً';

  @override
  String get appearanceBackgroundSource => 'مصدر الخلفية';

  @override
  String get appearancePreview => 'معاينة';

  @override
  String get appearanceAdjustments => 'التعديلات';

  @override
  String get appearancePreviewChat => 'المحادثة';

  @override
  String get appearancePreviewWorkspace => 'مساحة العمل';

  @override
  String get appearanceEnableBackground => 'تفعيل صورة الخلفية';

  @override
  String get appearanceEnableBackgroundSubtitle =>
      'تطبيقها على صفحتي المحادثة ومساحة العمل والحفظ تلقائياً';

  @override
  String get appearanceSourceLocal => 'صورة محلية';

  @override
  String get appearanceSourceRemote => 'رابط صورة';

  @override
  String get appearanceNoLocalImage => 'لم يتم اختيار صورة محلية بعد';

  @override
  String get appearancePickImage => 'اختيار صورة';

  @override
  String get appearanceRepickImage => 'اختيار مجدداً';

  @override
  String get appearanceRemoteImageUrl => 'رابط الصورة';

  @override
  String get appearanceRemoteImageUrlHint =>
      'https://example.com/background.jpg';

  @override
  String get appearanceBackgroundBlur => 'ضبابية الخلفية';

  @override
  String get appearanceBackgroundBlurSubtitle => 'ضبط ضبابية الطبقة فوق الصورة';

  @override
  String get appearanceOverlayIntensity => 'شدة الطبقة';

  @override
  String get appearanceOverlayIntensitySubtitle =>
      'زيادة الطبقة الموحدة لجعل الواجهة أنقى';

  @override
  String get appearanceOverlayBrightness => 'سطوع الطبقة';

  @override
  String get appearanceOverlayBrightnessSubtitle =>
      'تفتيح أو تعتيم الطبقة دون تعديل الصورة نفسها';

  @override
  String get appearanceChatTextSize => 'حجم نص المحادثة';

  @override
  String get appearanceChatTextSizeSubtitle =>
      'يؤثر فقط على رسائل المستخدم وردود الذكاء الاصطناعي ولوحة التفكير';

  @override
  String get appearanceTextColorTitle => 'لون نص المحادثة';

  @override
  String get appearanceTextColorSubtitle =>
      'يتكيف افتراضياً مع الخلفية، أو يمكنك تثبيت لون مخصص';

  @override
  String get appearanceTextColorAuto => 'تلقائي';

  @override
  String get appearanceCustomColorLabel => 'لون مخصص';

  @override
  String get appearanceCustomColorHint => '#FFFFFF أو #FF112233';

  @override
  String get appearancePreviewTip =>
      'يمكنك سحب الصورة والقرص للتكبير في المعاينة أعلاه. تبقى المعاينة قريبة من التأثير الفعلي.';

  @override
  String get appearanceColorWhite => 'أبيض';

  @override
  String get appearanceColorDarkGray => 'رمادي داكن';

  @override
  String get appearanceColorLightBlue => 'أزرق فاتح';

  @override
  String get appearanceColorNavy => 'كحلي';

  @override
  String get appearanceColorTeal => 'أزرق مخضر';

  @override
  String get appearanceColorWarmYellow => 'أصفر دافئ';

  @override
  String get appearanceInvalidHttpUrl => 'أدخل رابط صورة http(s) صالحاً';

  @override
  String get appearanceInvalidHexColor => 'أدخل #RRGGBB أو #AARRGGBB';

  @override
  String get appearanceInvalidHexColorFormat => 'رمز لون غير صالح';

  @override
  String appearancePickImageFailed(Object error) {
    return 'فشل اختيار الصورة: $error';
  }

  @override
  String get appearancePickLocalImageFirst => 'اختر صورة محلية أولاً';

  @override
  String get appearanceLocalImageMissing =>
      'لم تعد الصورة المحلية موجودة. يرجى اختيارها مجدداً';

  @override
  String appearanceAutosaveFailed(Object error) {
    return 'فشل الحفظ التلقائي: $error';
  }

  @override
  String get chatToolCalling => 'جارٍ استدعاء الأداة';

  @override
  String get chatFallbackReply =>
      'لا يمكنني إنشاء رد الآن. يرجى المحاولة مرة أخرى.';

  @override
  String get chatPermissionRequired => 'يجب تفعيل الأذونات قبل تشغيل المهام';

  @override
  String chatPermissionRequiredWithNames(Object names) {
    return 'فعّل هذه الأذونات قبل تشغيل المهام: $names';
  }

  @override
  String get chatRecentTerminalOutputNotice =>
      '[يتم عرض أحدث مخرجات الطرفية فقط]\n';

  @override
  String chatUserPrefix(Object text) {
    return 'المستخدم: $text\n';
  }

  @override
  String get permissionOverlay => 'الظهور فوق التطبيقات';

  @override
  String get permissionInstalledApps => 'الوصول إلى التطبيقات المثبتة';

  @override
  String get permissionPublicStorage => 'الوصول إلى التخزين العام';

  @override
  String get browserOverlayTitle => 'متصفح الوكيل';

  @override
  String get browserOverlayClose => 'إغلاق نافذة المتصفح';

  @override
  String get browserOverlayUnsupported =>
      'عرض أداة المتصفح غير مدعوم على هذه المنصة بعد';

  @override
  String get networkErrorMessage =>
      'عذراً، حدث تعثر في الشبكة للتو. يرجى إعادة الإرسال.';

  @override
  String get rateLimitErrorMessage =>
      'Omnibot مشغول الآن. يرجى المحاولة مرة أخرى بعد لحظة.';

  @override
  String get chatHistoryArchivedTitle => 'المحادثات المؤرشفة';

  @override
  String get chatHistoryTitle => 'سجل المحادثات';

  @override
  String get chatHistoryNoArchived => 'لا توجد محادثات مؤرشفة';

  @override
  String get chatHistoryEmpty => 'لا توجد محادثات بعد';

  @override
  String get chatHistoryArchivedToast => 'تمت الأرشفة';

  @override
  String get chatHistoryUnarchivedToast => 'تمت الإزالة من الأرشيف';

  @override
  String get chatHistoryArchiveFailed => 'تعذرت أرشفة المحادثة';

  @override
  String get chatHistoryUnarchiveFailed => 'تعذرت استعادة المحادثة';

  @override
  String get chatHistoryArchiveHint => 'اسحب لليسار على المحادثة لأرشفتها';

  @override
  String get homeDrawerArchive => 'أرشفة';

  @override
  String get homeDrawerNewChat => 'محادثة جديدة';

  @override
  String get webchatNoChats => 'ابدأ محادثة جديدة';

  @override
  String get memoryCenterTitle => 'مركز الذاكرة';

  @override
  String get memoryShortTermTitle => 'الذاكرة قصيرة المدى';

  @override
  String get memoryLongTermTitle => 'الذاكرة طويلة المدى';

  @override
  String get memoryNoShortTerm => 'لا توجد ذكريات قصيرة المدى بعد';

  @override
  String get memoryNoShortTermDesc =>
      'تستقر معلومات المعالجة من المحادثات في الذاكرة قصيرة المدى ثم تُنظَّم لاحقاً في الذاكرة طويلة المدى.';

  @override
  String get memoryFilteredNoShortTerm =>
      'لا توجد ذكريات قصيرة المدى ضمن عامل التصفية الحالي';

  @override
  String get memoryFilteredNoShortTermDesc =>
      'عد لاحقاً، ستظهر ذكريات قصيرة المدى جديدة تدريجياً.';

  @override
  String get memoryNoLongTerm => 'لم تتم تهيئة الذاكرة طويلة المدى بعد';

  @override
  String get memoryNoLongTermDesc =>
      'بمجرد تفعيل ميزة الذاكرة، ستتراكم ذكرياتك طويلة المدى عبر الجلسات هنا.';

  @override
  String get memoryDeleteConfirmTitle => 'هل أنت متأكد من الحذف؟';

  @override
  String get memoryDeleteWarning => 'لا يمكن التراجع عن هذا الإجراء';

  @override
  String get memoryEditDisabled => 'تعديل الذاكرة قصيرة المدى غير مدعوم';

  @override
  String get memoryDeleteDisabled => 'حذف الذاكرة قصيرة المدى غير مدعوم';

  @override
  String get memoryGreeting => 'مرحباً،\nسنحتفظ بذكرياتك معاً هنا.';

  @override
  String memorySelectedCount(Object n) {
    return 'تم تحديد $n';
  }

  @override
  String get memoryDeselectAll => 'إلغاء تحديد الكل';

  @override
  String get memoryEditTitle => 'تعديل الذاكرة';

  @override
  String get memoryIdLabel => 'معرّف الذاكرة';

  @override
  String get memoryMatchScore => 'درجة التطابق';

  @override
  String get memoryAdditionalInfo => 'معلومات إضافية';

  @override
  String get memoryAddLongTerm => 'إضافة ذاكرة طويلة المدى';

  @override
  String get memorySaveToLongTerm => 'حفظ في الذاكرة طويلة المدى';

  @override
  String get memoryLongTermAdded => 'تمت إضافة الذاكرة طويلة المدى';

  @override
  String get memoryEditLongTerm => 'تعديل الذاكرة طويلة المدى';

  @override
  String get memorySaveChanges => 'حفظ التغييرات';

  @override
  String get memoryDeleteLongTermConfirm => 'حذف هذه الذاكرة طويلة المدى؟';

  @override
  String get memoryLongTermDeleted => 'تم حذف الذاكرة طويلة المدى';

  @override
  String memoryLongTermFailed(Object error) {
    return 'فشلت عملية الذاكرة طويلة المدى: $error';
  }

  @override
  String get memoryNoMemories => 'لا توجد ذكريات';

  @override
  String get memoryNoMemoriesDesc => 'ابدأ بالاستكشاف وأضف المحتوى الذي يعجبك';

  @override
  String get pluginMarketTitle => 'متجر الإضافات';

  @override
  String get pluginMarketEmpty => 'لا توجد إضافات متاحة';

  @override
  String get pluginMarketEmptyDesc =>
      'ستظهر الإضافات الرسمية هنا بمجرد الاتصال';

  @override
  String get pluginInstall => 'تثبيت';

  @override
  String get pluginUpdate => 'تحديث';

  @override
  String get pluginUninstall => 'إلغاء التثبيت';

  @override
  String get pluginCancel => 'إلغاء';

  @override
  String get pluginNoDescription => 'لا يوجد وصف';

  @override
  String get pluginIncompatible => 'هذه الإضافة غير متوافقة مع الإصدار الحالي';

  @override
  String get pluginLoadFailed => 'فشل تحميل متجر الإضافات';

  @override
  String get pluginInstallFailed => 'فشل تثبيت الإضافة';

  @override
  String get pluginUpdateFailed => 'فشل تحديث الإضافة';

  @override
  String get pluginToggleFailed => 'فشل تبديل حالة الإضافة';

  @override
  String get pluginUninstallFailed => 'فشل إلغاء تثبيت الإضافة';

  @override
  String get pluginUninstallTitle => 'إلغاء تثبيت الإضافة';

  @override
  String pluginUninstallConfirmMsg(Object name) {
    return 'إلغاء تثبيت \"$name\"؟';
  }

  @override
  String pluginInstalledMsg(Object name) {
    return 'تم تثبيت $name';
  }

  @override
  String pluginUpdatedMsg(Object name) {
    return 'تم تحديث $name';
  }

  @override
  String pluginEnabledMsg(Object name) {
    return 'تم تفعيل $name';
  }

  @override
  String pluginDisabledMsg(Object name) {
    return 'تم تعطيل $name';
  }

  @override
  String pluginUninstalledMsg(Object name) {
    return 'تم إلغاء تثبيت $name';
  }

  @override
  String get pluginKindBundledModule => 'وحدة مدمجة';

  @override
  String get pluginKindRuntimeBundle => 'حزمة تشغيل';

  @override
  String get pluginKindCompanionApp => 'تطبيق مرافق';

  @override
  String get pluginDetailTitle => 'تفاصيل الإضافة';

  @override
  String get pluginSearchHint => 'ابحث في الإضافات أو الأوصاف أو القدرات';

  @override
  String get pluginSearchEmpty => 'لا توجد إضافات مطابقة';

  @override
  String get pluginAboutTitle => 'حول';

  @override
  String get pluginCapabilitiesTitle => 'القدرات';

  @override
  String get pluginNoCapabilities => 'لا تعلن هذه الإضافة عن قدرات إضافية';

  @override
  String get pluginInformationTitle => 'المعلومات';

  @override
  String get pluginPublisherLabel => 'المطور';

  @override
  String get pluginVersionLabel => 'الإصدار';

  @override
  String get pluginTypeLabel => 'النوع';

  @override
  String get pluginDownloadSizeLabel => 'حجم التنزيل';

  @override
  String get pluginInterfaceVersionLabel => 'إصدار الواجهة';

  @override
  String get pluginStatusInstalled => 'مثبتة';

  @override
  String get pluginStatusEnabled => 'مفعلة';

  @override
  String get pluginStatusNotInstalled => 'غير مثبتة';

  @override
  String get pluginEnableTitle => 'تفعيل الإضافة';

  @override
  String get pluginEnableDescription =>
      'السماح للوكيل باستخدام قدرات هذه الإضافة';

  @override
  String get pluginRetry => 'إعادة المحاولة';

  @override
  String get skillStoreTitle => 'متجر المهارات';

  @override
  String get skillBuiltin => 'مدمجة';

  @override
  String get skillOfficial => 'رسمية';

  @override
  String get skillUser => 'المستخدم';

  @override
  String get skillInstalled => 'مثبتة';

  @override
  String get skillNotInstalled => 'غير مثبتة';

  @override
  String get skillEnabled => 'مفعلة';

  @override
  String get skillDisabled => 'معطلة';

  @override
  String get skillInstall => 'تثبيت';

  @override
  String get skillDelete => 'حذف';

  @override
  String get skillEmpty => 'لا توجد مهارات متاحة';

  @override
  String get skillNoDescription => 'لا يوجد وصف';

  @override
  String get skillBuiltinRemovedDesc =>
      'تمت إزالة هذه المهارة المدمجة من مساحة العمل. يمكنك إعادة تثبيتها في أي وقت.';

  @override
  String get skillDeleteTitle => 'حذف المهارة';

  @override
  String skillDeleteConfirmMsg(Object name) {
    return 'حذف \"$name\"؟';
  }

  @override
  String get skillDeleted => 'تم الحذف';

  @override
  String get skillDeleteFailed => 'فشل الحذف';

  @override
  String skillInstalledMsg(Object name) {
    return 'تم تثبيت $name';
  }

  @override
  String get skillInstallFailed => 'فشل التثبيت';

  @override
  String skillEnabledMsg(Object name) {
    return 'تم تفعيل $name';
  }

  @override
  String skillDisabledMsg(Object name) {
    return 'تم تعطيل $name';
  }

  @override
  String get skillToggleFailed => 'فشل التبديل';

  @override
  String get skillSyncOfficialTooltip => 'تثبيت/تحديث المهارات الرسمية';

  @override
  String skillSyncOfficialSuccess(Object count) {
    return 'تمت مزامنة المهارات الرسمية ($count)';
  }

  @override
  String get skillSyncOfficialFailed => 'فشلت مزامنة المهارات الرسمية';

  @override
  String get skillLoadFailed => 'فشل تحميل المهارات';

  @override
  String get modelProviderConfigTitle => 'إعداد المزود';

  @override
  String get modelProviderConfigDesc =>
      'إضافة وتبديل وصيانة أسماء مزودي خدمة النماذج وعناوينها ومفاتيحها.';

  @override
  String get modelProviderName => 'اسم المزود';

  @override
  String get modelProviderNameHint => 'مثال: DeepSeek';

  @override
  String get modelProviderBaseUrlHint =>
      'أضف # في النهاية لتعطيل الإكمال التلقائي لمسار الطلب';

  @override
  String get modelProviderApiKeyHint =>
      'ستُرسل الطلبات دون مصادقة عند ترك مفتاح API فارغاً.';

  @override
  String get modelListTitle => 'قائمة النماذج';

  @override
  String get modelListDesc =>
      'يدعم إضافة النماذج يدوياً أو جلب قائمة النماذج البعيدة من المزود الحالي.';

  @override
  String modelListCount(Object count) {
    return 'إجمالي $count نموذجاً';
  }

  @override
  String get modelAddPrompt => 'يرجى إضافة نموذج!';

  @override
  String get modelBuiltinProvider => 'مزود مدمج';

  @override
  String get modelIdEmpty =>
      'لا يمكن أن يكون معرّف النموذج فارغاً ولا أن يبدأ بـ \'scene.\'';

  @override
  String get modelAlreadyExists => 'النموذج موجود بالفعل';

  @override
  String get modelAdded => 'تمت إضافة النموذج';

  @override
  String get modelDeleted => 'تم حذف النموذج';

  @override
  String get modelDeleteFailed => 'فشل حذف النموذج';

  @override
  String get modelIdHint => 'أدخل معرّف النموذج';

  @override
  String get modelAddProviderTitle => 'إضافة مزود';

  @override
  String get modelAddButton => 'إضافة';

  @override
  String get modelProviderAdded => 'تمت إضافة المزود';

  @override
  String modelProviderAddFailed(Object error) {
    return 'فشلت إضافة المزود: $error';
  }

  @override
  String get modelDeleteProviderTitle => 'حذف المزود';

  @override
  String modelDeleteProviderMsg(Object name) {
    return 'حذف \"$name\"؟ سيتم الاحتفاظ بارتباطات المشاهد، ولكنك ستحتاج إلى إعادة اختيار مزود متاح.';
  }

  @override
  String get modelProviderDeleted => 'تم حذف المزود';

  @override
  String modelProviderDeleteFailed(Object error) {
    return 'فشل حذف المزود: $error';
  }

  @override
  String get modelProviderLoadFailed => 'فشل تحميل إعدادات مزود النماذج';

  @override
  String modelProviderSwitchFailed(Object error) {
    return 'فشل تبديل المزودين: $error';
  }

  @override
  String get modelProviderBaseUrlRequired => 'أدخل رابط Base URL أولاً';

  @override
  String get modelProviderInvalidBaseUrl =>
      'أدخل رابط Base URL بصيغة http(s) صالحة';

  @override
  String modelProviderFetchedModels(Object count) {
    return 'تم جلب $count نموذجاً';
  }

  @override
  String modelProviderFetchFailed(Object error) {
    return 'فشل جلب قائمة النماذج: $error';
  }

  @override
  String get sceneModelMapping => 'ربط المشاهد';

  @override
  String get sceneModelMappingDesc =>
      'اربط المزودين والنماذج حسب المشهد. ستستمر المشاهد غير المرتبطة في استخدام النموذج الافتراضي.';

  @override
  String get sceneModelRefreshList => 'تحديث قائمة النماذج';

  @override
  String get sceneModelSearchHint =>
      'انقر على الزر الموجود على اليمين للبحث والطي واختيار النماذج حسب المزود؛ يظل شريط البحث العلوي ثابتاً.';

  @override
  String get sceneModelNoScenes => 'لا توجد مشاهد قابلة للإعداد';

  @override
  String get sceneModelLoadFailed => 'فشل تحميل إعدادات نماذج المشاهد';

  @override
  String sceneModelPartialUpdateFailed(Object profiles) {
    return 'تم تحديث بعض النماذج، لكن المزودين التاليين فشلوا: $profiles';
  }

  @override
  String sceneModelUpdatedModels(Object count) {
    return 'تم تحديث $count نموذجاً';
  }

  @override
  String sceneModelRefreshFailed(Object error) {
    return 'فشل تحديث قائمة النماذج: $error';
  }

  @override
  String get sceneModelInvalidModelId =>
      'لا يمكن أن يبدأ معرّف النموذج بـ scene.';

  @override
  String sceneModelBoundToast(Object scene, Object model) {
    return '$scene يستخدم الآن $model';
  }

  @override
  String sceneModelSaveFailed(Object scene, Object error) {
    return 'فشل حفظ $scene: $error';
  }

  @override
  String sceneModelBindingCleared(Object scene) {
    return 'تم مسح الربط للمشهد $scene';
  }

  @override
  String sceneModelDefaultRestored(Object scene) {
    return 'عاد $scene إلى النموذج الافتراضي';
  }

  @override
  String sceneModelClearFailed(Object scene, Object error) {
    return 'فشل مسح $scene: $error';
  }

  @override
  String get modelsNoAvailableModels => 'لا توجد نماذج متاحة';

  @override
  String get alarmSaved => 'تم حفظ إعدادات المنبه';

  @override
  String get alarmRingtoneSource => 'مصدر النغمة';

  @override
  String get alarmSystemDefault => 'افتراضي النظام';

  @override
  String get alarmSystemDefaultDesc => 'لا يتطلب إعداداً إضافياً، أفضل توافق';

  @override
  String get alarmLocalMp3 => 'ملف MP3 محلي';

  @override
  String get alarmLocalMp3Desc => 'اختر ملف MP3 من هاتفك كنغمة للمنبه';

  @override
  String get alarmMp3Url => 'رابط MP3';

  @override
  String get alarmMp3UrlDesc =>
      'استخدم رابط HTTP(S) لتشغيل ملف MP3 عبر الإنترنت';

  @override
  String get alarmAudioPermissionDenied => 'لم يُمنح إذن قراءة الصوت';

  @override
  String get alarmInvalidFilePath =>
      'مسار الملف غير صالح، يرجى الاختيار مجدداً';

  @override
  String get alarmSelectLocalFirst => 'يرجى اختيار ملف MP3 محلي أولاً';

  @override
  String get alarmEnterHttpsUrl => 'يرجى إدخال رابط MP3 بصيغة HTTP(S)';

  @override
  String get alarmLocalFile => 'ملف محلي';

  @override
  String get alarmSelectMp3 => 'اختر ملف MP3';

  @override
  String get authorizePageTitle => 'تصريح أذونات التطبيق';

  @override
  String get authorizeReceiveNotifications => 'استلام إشعارات الرسائل';

  @override
  String get authorizeNotificationsDesc =>
      'فعّل هذا الخيار للحصول على تحديثات تقدم المهام في الوقت المناسب';

  @override
  String get storageUsageTitle => 'استخدام التخزين';

  @override
  String get storageUsageSubtitle =>
      'عرض تفاصيل استخدام التخزين والتنظيف حسب الفئة';

  @override
  String get storageAnalyzeFailed => 'فشل تحليل التخزين، يرجى المحاولة مجدداً';

  @override
  String storageCategoryCleaned(Object name, Object size) {
    return 'تم تنظيف $name وتحرير $size';
  }

  @override
  String get storageCleanFailed => 'فشل التنظيف، يرجى المحاولة لاحقاً';

  @override
  String storageCleanCategory(Object name) {
    return 'تنظيف $name';
  }

  @override
  String get storageCleanConfirmMsg => 'هل تؤكد تنظيف هذه الفئة؟';

  @override
  String get storageCleanScope => 'نطاق التنظيف';

  @override
  String get storageCleanAll => 'الكل';

  @override
  String get storageClean7Days => 'قبل 7 أيام';

  @override
  String get storageClean30Days => 'قبل 30 يوماً';

  @override
  String storageStrategyName(Object name) {
    return 'الاستراتيجية: $name';
  }

  @override
  String storageStrategyDone(Object size) {
    return 'اكتملت الاستراتيجية، تم تحرير $size';
  }

  @override
  String storageStrategyPartialDone(Object count, Object size) {
    return 'اكتملت الاستراتيجية، تم تحرير $size، لم تنجح $count عناصر بالكامل';
  }

  @override
  String get storageStrategyFailed => 'فشلت الاستراتيجية، يرجى المحاولة لاحقاً';

  @override
  String get storageLoadFailed => 'فشل التحميل';

  @override
  String get storageReanalyze => 'إعادة التحليل';

  @override
  String get storageTotalUsage => 'إجمالي الاستخدام';

  @override
  String get storageAppSize => 'حجم التطبيق';

  @override
  String get storageUserData => 'بيانات المستخدم';

  @override
  String get storageCleanable => 'قابل للتنظيف';

  @override
  String storageStatsSource(Object source) {
    return 'مصدر الإحصائيات: $source';
  }

  @override
  String storagePackageName(Object name) {
    return 'الحزمة الحالية: $name';
  }

  @override
  String get storageTrendFirst =>
      'هذا هو التحليل الأول. ستظهر اتجاهات الاستخدام في التحليلات القادمة.';

  @override
  String get storageSmartCleanup => 'تنظيف ذكي';

  @override
  String get storageExecute => 'تنفيذ';

  @override
  String get storageUsageAnalysis => 'تحليل الاستخدام';

  @override
  String get storageClean => 'تنظيف';

  @override
  String get storageRiskLow => 'مخاطرة منخفضة';

  @override
  String get storageRiskCaution => 'حذر';

  @override
  String get storageRiskHigh => 'مخاطرة عالية';

  @override
  String get storageReadOnly => 'للقراءة فقط';

  @override
  String get storageSystemStats => 'إحصائيات النظام (أقرب لإعدادات النظام)';

  @override
  String get storageDirectoryScan => 'تقدير مسح المجلدات';

  @override
  String get storageAdditionalInfo => 'معلومات إضافية';

  @override
  String get storageCatAppBinary => 'ملفات التطبيق التنفيذية';

  @override
  String get storageCatAppBinaryDesc => 'ملفات التطبيق المثبتة (APK/AAB split)';

  @override
  String get storageCatCache => 'ذاكرة التخزين المؤقت';

  @override
  String get storageCatCacheDesc => 'ملفات مؤقتة وذاكرة صور، آمنة للتنظيف';

  @override
  String get storageCatCacheHint =>
      'ستُعاد إنشاؤها تلقائياً أثناء الاستخدام بعد التنظيف';

  @override
  String get storageCatConversation => 'سجل المحادثات';

  @override
  String get storageCatConversationDesc =>
      'سجل الدردشة وتنفيذ الأدوات (تقديري)';

  @override
  String get storageCatConversationHint =>
      'سيحذف سجلات الرسائل التاريخية ولا يمكن استعادتها';

  @override
  String get storageCatDatabaseOther => 'قواعد بيانات أخرى';

  @override
  String get storageCatDatabaseOtherDesc => 'الفهارس وجداول النظام';

  @override
  String get storageCatWorkspaceBrowser => 'مخلفات متصفح مساحة العمل';

  @override
  String get storageCatWorkspaceBrowserDesc =>
      'لقطات المتصفح والتنزيلات والملفات الوسيطة';

  @override
  String get storageCatWorkspaceBrowserHint =>
      'سيحذف الملفات الوسيطة لأداة المتصفح';

  @override
  String get storageCatWorkspaceOffloads => 'ملفات مساحة العمل المؤجلة';

  @override
  String get storageCatWorkspaceOffloadsDesc =>
      'مخرجات الأدوات غير المتصلة والملفات المؤقتة';

  @override
  String get storageCatWorkspaceOffloadsHint =>
      'يحذف المخرجات المحفوظة محلياً فقط ولا يؤثر على الوظائف الأساسية';

  @override
  String get storageCatWorkspaceAttachments => 'مرفقات مساحة العمل';

  @override
  String get storageCatWorkspaceAttachmentsDesc =>
      'ملفات المرفقات المستخدمة في المهام السابقة';

  @override
  String get storageCatWorkspaceAttachmentsHint =>
      'قد يؤثر على عرض المرفقات في المهام السابقة';

  @override
  String get storageCatWorkspaceShared => 'مشاركات مساحة العمل';

  @override
  String get storageCatWorkspaceSharedDesc =>
      'ملفات مساحة العمل المشتركة عبر المهام';

  @override
  String get storageCatWorkspaceSharedHint =>
      'قد يؤثر على المهام اللاحقة التي تعيد استخدام الملفات المشتركة';

  @override
  String get storageCatWorkspaceMemory => 'بيانات ذاكرة مساحة العمل';

  @override
  String get storageCatWorkspaceMemoryDesc =>
      'الذاكرة طويلة/قصيرة المدى وبيانات الفهرس';

  @override
  String get storageCatWorkspaceUserFiles => 'ملفات المستخدم في مساحة العمل';

  @override
  String get storageCatWorkspaceUserFilesDesc =>
      'الملفات التي حفظها المستخدم يدوياً في مساحة العمل';

  @override
  String get storageCatTerminalLocal => 'بيئة تشغيل الطرفية (محلي)';

  @override
  String get storageCatTerminalLocalDesc =>
      'مجلد التشغيل المحلي لطرفية Alpine/Ubuntu';

  @override
  String get storageCatTerminalLocalHint =>
      'سيحذف المجلد المحلي للطرفية وسيتطلب إعادة التهيئة';

  @override
  String get storageCatTerminalBootstrap => 'بيئة تشغيل الطرفية (التمهيد)';

  @override
  String get storageCatTerminalBootstrapDesc =>
      'ملفات التمهيد proot/lib/rootfs';

  @override
  String get storageCatTerminalBootstrapHint =>
      'سيحذف ملفات تمهيد الطرفية وسيتطلب إعادة التهيئة';

  @override
  String get storageCatSharedDrafts => 'المسودات المشتركة';

  @override
  String get storageCatSharedDraftsDesc =>
      'ذاكرة مسودات الاستيراد من المشاركة الخارجية';

  @override
  String get storageCatSharedDraftsHint => 'سيحذف مرفقات المسودات غير المرسلة';

  @override
  String get storageCatMcpInbox => 'صندوق وارد MCP';

  @override
  String get storageCatMcpInboxDesc => 'مجلد استقبال نقل ملفات MCP';

  @override
  String get storageCatMcpInboxHint =>
      'سيحذف الملفات الموجودة في صندوق وارد MCP';

  @override
  String get storageCatLegacyWorkspace => 'بيانات قديمة';

  @override
  String get storageCatLegacyWorkspaceDesc =>
      'مجلدات مساحة العمل القديمة المتبقية بعد الترقية';

  @override
  String get storageCatLegacyWorkspaceHint =>
      'تأكد من عدم الحاجة إليها قبل التنظيف';

  @override
  String get storageCatOtherUserData => 'بيانات أخرى';

  @override
  String get storageCatOtherUserDataDesc => 'بيانات لا تطابق أي قاعدة فئة';

  @override
  String get storageStrategySafeQuick => 'تنظيف سريع وآمن';

  @override
  String get storageStrategySafeQuickDesc =>
      'إعطاء الأولوية لتنظيف الذاكرة المؤقتة منخفضة المخاطرة والملفات المؤقتة';

  @override
  String get storageStrategyBalanceDeep => 'تنظيف عميق متوازن';

  @override
  String get storageStrategyBalanceDeepDesc =>
      'تحرير مساحة أكبر مع الحفاظ على بيانات وملفات المستخدم الأساسية';

  @override
  String get storageStrategyFree1gb => 'هدف تحرير 1GB';

  @override
  String get storageStrategyFree1gbDesc =>
      'التنظيف بترتيب الأعلى قيمة لتحقيق هدف تحرير 1GB';

  @override
  String get storageHintConversation =>
      'إذا لم تتحرر المساحة، أعد دخول الصفحة وشغّل \"إعادة التحليل\"';

  @override
  String get storageHintTerminal =>
      'بعد تنظيف بيئة الطرفية، يمكنك إعادة تهيئتها من صفحة بيئة الطرفية';

  @override
  String get storageHintGeneral =>
      'إذا فشل التنظيف، حاول مرة أخرى لاحقاً أو أعد تشغيل التطبيق';

  @override
  String get storageHintNotCleanable => 'هذه الفئة غير قابلة للتنظيف حالياً';

  @override
  String get storageHintSkipped => 'تم تخطي هذه الفئة (اختيارية)';

  @override
  String storageCleanPartialFailed(Object hint) {
    return 'فشل تنظيف بعض العناصر: $hint';
  }

  @override
  String get storageCleanPartialFailedGeneric =>
      'فشل تنظيف بعض الملفات، يرجى المحاولة لاحقاً';

  @override
  String storageTrendVsLast(Object cleanable, Object total) {
    return 'مقارنة بآخر تحليل: الإجمالي $total، القابل للتنظيف $cleanable';
  }

  @override
  String storageLastAnalyzed(Object time) {
    return 'آخر تحليل: $time';
  }

  @override
  String get aboutDescription =>
      'Omnibot هو تطبيق مساعد ذكاء اصطناعي يرتكز على\nالمحادثة الذكية، باستخدام الفهم الدلالي\nوالتعلم المستمر للمساعدة في معالجة المعلومات\nودعم القرار والإدارة اليومية.';

  @override
  String get aboutBetaProgramTitle => 'الانضمام للاختبار التجريبي';

  @override
  String get aboutBetaProgramDescription =>
      'احصل على تحديثات بيتا الرباعية بشكل أسرع.';

  @override
  String get aboutBetaProgramToggleFailed =>
      'فشل تحديث تفضيل الاختبار التجريبي';

  @override
  String get aboutPreferencesSectionTitle => 'التحديث والاختبار';

  @override
  String get aboutApkSourceTitle => 'مصدر تنزيل APK';

  @override
  String get aboutApkSourceDescription =>
      'اختر مصدر تنزيل تحديثات التطبيق وواجهة الويب للخدمة المحلية.';

  @override
  String get aboutApkSourceDisclaimer =>
      'باستخدامك هذا التطبيق، فإنك توافق على سياسة الخصوصية الخاصة بنا وتوافق على جمع معلومات استخدام مجهولة المصدر عبر خادم الموقع مفتوح المصدر للمساعدة في تحسين البرنامج. تتحمل وحدك مسؤولية أي خسارة أو عواقب تنشأ عن استخدامك للتطبيق.';

  @override
  String get aboutApkSourceOptionCnb => 'موقع Omnibot';

  @override
  String get aboutApkSourceOptionCnbDescription => 'مُستضاف عبر موقع Omnibot';

  @override
  String get aboutApkSourceOptionGithub => 'GitHub';

  @override
  String get aboutApkSourceOptionGithubDescription => 'مصدر الإصدارات الرسمي';

  @override
  String get aboutApkSourceSwitchFailed => 'فشل تبديل مصدر تنزيل APK';

  @override
  String get aboutUpdateHintDefault =>
      'تحقق من التحديثات للحصول على أحدث إصدار';

  @override
  String get workspaceMemoryLoadFailed => 'فشل تحميل إعداد ذاكرة مساحة العمل';

  @override
  String get agentSoulSaved => 'تم حفظ إعداد روح الوكيل';

  @override
  String get agentSoulSaveFailed => 'فشل حفظ إعداد روح الوكيل';

  @override
  String get chatPromptSaved => 'تم حفظ موجه النظام الخاص بالمحادثة فقط';

  @override
  String get chatPromptSaveFailed => 'فشل حفظ موجه النظام الخاص بالمحادثة فقط';

  @override
  String get workspaceMemorySaved => 'تم حفظ MEMORY.md';

  @override
  String get workspaceMemorySaveFailed => 'فشل حفظ MEMORY.md';

  @override
  String get workspaceEmbeddingToggleFailed =>
      'فشل تحديث مفتاح التضمين الدلالي للذاكرة';

  @override
  String get workspaceRollupToggleFailed => 'فشل تحديث مفتاح التلخيص الليلي';

  @override
  String get workspaceRollupDone => 'اكتمل التلخيص';

  @override
  String get workspaceRollupFailed => 'فشل التلخيص';

  @override
  String get workspaceNone => 'لا يوجد';

  @override
  String get workspaceMemoryTitle => 'ذاكرة مساحة العمل';

  @override
  String get workspaceMemoryCapability => 'قدرة الذاكرة';

  @override
  String get workspaceEmbeddingReady => 'تم الإعداد، البحث بالمتجهات متاح';

  @override
  String get workspaceEmbeddingNotReady => 'غير مُعد، سيعود للبحث المعجمي';

  @override
  String get workspaceGoToConfig =>
      'انتقل إلى إعداد نماذج المشاهد لإعداد نموذج التضمين';

  @override
  String get workspaceNightlyRollup => 'تلخيص الذاكرة الليلي (22:00)';

  @override
  String workspaceLastRun(Object time) {
    return 'آخر تشغيل: $time';
  }

  @override
  String workspaceNextRun(Object time) {
    return 'التشغيل التالي: $time';
  }

  @override
  String get workspaceRollupNow => 'لخّص الآن';

  @override
  String get workspaceSettingsAndMemory => 'إعدادات الوكيل والذاكرة';

  @override
  String get agentSoulSetting => 'روح الوكيل';

  @override
  String get chatPromptSetting => 'موجه النظام للمحادثة فقط';

  @override
  String get workspaceMemoryMd => 'MEMORY.md (الذاكرة طويلة المدى)';

  @override
  String get alpineNodeJs => 'بيئة تشغيل Node.js';

  @override
  String get alpineNpm => 'مدير حزم Node.js';

  @override
  String get alpineGit => 'التحكم بالإصدارات Git';

  @override
  String get alpinePython => 'مفسر Python';

  @override
  String get alpinePip => 'مشاريع وحزم Python';

  @override
  String get alpinePipInstall => 'مثبت حزم Python';

  @override
  String get alpineCodex => 'OpenAI Codex CLI لوكلاء ACP';

  @override
  String get alpineClaudeCode => 'Anthropic Claude Code CLI لوكلاء ACP';

  @override
  String get alpineOpenCode => 'OpenCode CLI مع دعم ACP المدمج';

  @override
  String get alpineKimiCode => 'Kimi Code CLI الرسمي وواجهة الويب المحلية';

  @override
  String get alpinePi => 'Pi Agent مع دعم أدوات MCP';

  @override
  String get alpineSshClient => 'عميل SSH';

  @override
  String get alpineSshpass => 'مساعد كلمة مرور SSH';

  @override
  String get alpineOpenSshServer => 'خادم OpenSSH';

  @override
  String get alpineDetectFailed => 'فشل فحص بيئة الطرفية';

  @override
  String get alpineBootTasksLoadFailed => 'فشل تحميل مهام بدء التشغيل';

  @override
  String get alpineConfigOpenFailed => 'فشل فتح إعدادات بيئة الطرفية';

  @override
  String get alpineBootTaskAdded => 'تمت إضافة مهمة بدء التشغيل';

  @override
  String get alpineBootTaskUpdated => 'تم تحديث مهمة بدء التشغيل';

  @override
  String get alpineBootTaskSaveFailed => 'فشل حفظ مهمة بدء التشغيل';

  @override
  String get alpineBootEnabled => 'تم تفعيل التشغيل التلقائي عند فتح التطبيق';

  @override
  String get alpineBootDisabled => 'تم تعطيل التشغيل التلقائي';

  @override
  String get alpineBootTaskUpdateFailed => 'فشل تحديث المهمة';

  @override
  String get alpineDeleteBootTask => 'حذف مهمة بدء التشغيل';

  @override
  String alpineDeleteBootTaskMsg(Object name) {
    return 'حذف \"$name\"؟';
  }

  @override
  String get alpineBootTaskDeleted => 'تم حذف مهمة بدء التشغيل';

  @override
  String get alpineBootTaskDeleteFailed => 'فشل حذف المهمة';

  @override
  String get alpineCommandSent => 'تم إرسال أمر البدء';

  @override
  String get alpineStartFailed => 'فشل بدء المهمة';

  @override
  String get alpineDetecting => 'جارٍ فحص البيئة';

  @override
  String alpineStartConfig(Object count) {
    return 'بدء الإعداد ($count عناصر)';
  }

  @override
  String get alpineAllReady => 'الكل جاهز';

  @override
  String get alpineDetectingDesc =>
      'فحص معلومات إصدارات أدوات التطوير الشائعة في نظام الطرفية المحدد.';

  @override
  String alpineReadyCount(Object ready, Object total) {
    return '$ready/$total عناصر جاهزة في نظام الطرفية المحدد. تحقق من العناصر المفقودة وقم بإعدادها تلقائياً في ReTerminal.';
  }

  @override
  String get alpineBootTasks => 'مهام بدء التشغيل';

  @override
  String get alpineBootTasksDesc =>
      'عند فتح Omnibot، يتم فحص المهام المفعلة في الخلفية وتُبدأ الأوامر في جلسة ReTerminal المقابلة. مناسبة للخدمات المستمرة.';

  @override
  String get alpineAddTask => 'إضافة مهمة';

  @override
  String get alpineOpenTerminal => 'فتح الطرفية';

  @override
  String get alpineNoTasksDesc =>
      'لا توجد مهام. يمكنك إضافة أوامر مستمرة مثل `python app.py` أو `node server.js` أو `./start.sh`.';

  @override
  String get alpineBootOnAppOpen => 'البدء بعد فتح التطبيق عند التشغيل';

  @override
  String get alpineNotEnabled => 'غير مفعل';

  @override
  String get alpineRunning => 'قيد التشغيل';

  @override
  String get alpineStartNow => 'ابدأ الآن';

  @override
  String get alpineEdit => 'تعديل';

  @override
  String get alpineVersionDetected => 'تم اكتشاف الإصدار';

  @override
  String get alpineVersionNotFound => 'غير مكتشف';

  @override
  String get alpineTaskNameHint => 'أدخل اسم المهمة';

  @override
  String get alpineCommandHint => 'أدخل أمر البدء';

  @override
  String get alpineEditBootTask => 'تعديل مهمة بدء التشغيل';

  @override
  String get alpineAddBootTask => 'إضافة مهمة بدء التشغيل';

  @override
  String get alpineTaskName => 'اسم المهمة';

  @override
  String get alpineTaskNameExample => 'مثال: خدمة API محلية';

  @override
  String get alpineStartCommand => 'أمر البدء';

  @override
  String get alpineCommandExample => 'مثال: python app.py أو pnpm start';

  @override
  String get alpineWorkDir => 'مجلد العمل';

  @override
  String get alpineBootAutoStart => 'تشغيل تلقائي عند فتح Omnibot';

  @override
  String get alpineDevEnv => 'بيئة التطوير';

  @override
  String get alpineAiAgent => 'وكيل الذكاء الاصطناعي';

  @override
  String get alpineEnvConfig => 'إعداد البيئة';

  @override
  String alpineWorkDirValue(Object dir) {
    return 'مجلد العمل: $dir';
  }

  @override
  String get workspaceEmbeddingRetrieval =>
      'الاسترجاع بالتضمين الدلالي للذاكرة';

  @override
  String get chatHistoryStartConversation => 'بدء محادثة';

  @override
  String get homeDrawerSearching => 'جارٍ البحث في المحادثات...';

  @override
  String get homeDrawerNoResults => 'لم يتم العثور على محادثات مطابقة';

  @override
  String get homeDrawerSearchHint2 =>
      'جرّب كلمات مفتاحية أقصر أو أعد صياغة بحثك';

  @override
  String get homeDrawerSearchResults => 'نتائج البحث';

  @override
  String get homeDrawerResultCount => 'نتيجة';

  @override
  String get homeDrawerScheduled => 'مجدول';

  @override
  String get homeDrawerScheduledTasks => 'المهام المجدولة';

  @override
  String get homeDrawerPinnedConversations => 'المحادثات المثبتة';

  @override
  String get homeDrawerAgentSection => 'الوكيل';

  @override
  String get homeDrawerOmniAiSection => 'OmniAi';

  @override
  String get homeDrawerChatOnlySection => 'دردشة فقط';

  @override
  String get homeDrawerAgentNoProject => 'أخرى';

  @override
  String get homeDrawerGreeting => 'مرحباً!';

  @override
  String get homeDrawerWelcome => 'مرحباً بك في Omnibot';

  @override
  String get homeDrawerDawnGreeting => 'في وقت متأخر من الليل';

  @override
  String get homeDrawerDawnSub => 'ما زلت مستيقظاً؟';

  @override
  String get homeDrawerDawnGreeting2 => 'قبيل الفجر';

  @override
  String get homeDrawerDawnSub2 => 'استيقاظ مبكر، اعتنِ بنفسك!';

  @override
  String get homeDrawerDawnGreeting3 => 'منتصف ليل هادئ';

  @override
  String get homeDrawerDawnSub3 => 'تذكر أن تأخذ قسطاً من الراحة.';

  @override
  String get homeDrawerMorningGreeting => 'صباح الخير!';

  @override
  String get homeDrawerMorningSub => 'ابدأ يومك بنشاط';

  @override
  String get homeDrawerMorningGreeting2 => 'صباح النور!';

  @override
  String get homeDrawerMorningSub2 => 'بدأ يوم جديد';

  @override
  String get homeDrawerForenoonGreeting => 'ضحى مبارك!';

  @override
  String get homeDrawerForenoonSub => 'قم بإطالة سريعة للكتفين';

  @override
  String get homeDrawerForenoonGreeting2 => 'وتيرة رائعة!';

  @override
  String get homeDrawerForenoonSub2 => 'استمر على هذا النحو';

  @override
  String get homeDrawerLunchGreeting => 'وقت الغداء!';

  @override
  String get homeDrawerLunchSub => 'تناول وجبة جيدة';

  @override
  String get homeDrawerLunchGreeting2 => 'طاب ظهيرتك~';

  @override
  String get homeDrawerLunchSub2 => 'خذ استراحة قصيرة بعد الغداء';

  @override
  String get homeDrawerLunchGreeting3 => 'محتار ماذا تأكل؟';

  @override
  String get homeDrawerLunchSub3 => 'دع Omnibot يقترح عليك';

  @override
  String get homeDrawerAfternoonGreeting => 'وقت استراحة الشاي';

  @override
  String get homeDrawerAfternoonSub => 'أنت قادر على ذلك!';

  @override
  String get homeDrawerAfternoonGreeting2 => 'أرح نظرك قليلاً';

  @override
  String get homeDrawerAfternoonSub2 => 'جدد نشاط عينيك للحظة';

  @override
  String get homeDrawerEveningGreeting => 'خذ وقتك في طريق العودة';

  @override
  String get homeDrawerEveningSub => 'استرخِ هذه الليلة';

  @override
  String get homeDrawerEveningGreeting2 => 'نسيم المساء';

  @override
  String get homeDrawerEveningSub2 => 'شعور لطيف، أليس كذلك؟';

  @override
  String get homeDrawerEveningGreeting3 => 'يوم طويل اليوم';

  @override
  String get homeDrawerEveningSub3 => 'كافئ نفسك بوجبة شهية';

  @override
  String get homeDrawerNightGreeting => 'مساء الخير!';

  @override
  String get homeDrawerNightSub => 'استمتع بوقتك الخاص';

  @override
  String get homeDrawerNightGreeting2 => 'الليل يرخِي سدوله';

  @override
  String get homeDrawerNightSub2 => 'استعد للنوم باكراً';

  @override
  String get homeDrawerNightGreeting3 => 'حان وقت الراحة';

  @override
  String get homeDrawerNightSub3 => 'دع Omnibot يضبط لك منبهاً';

  @override
  String get homeDrawerLateNightGreeting => 'ضع الهاتف جانباً ونم باكراً';

  @override
  String get homeDrawerLateNightSub => 'اشحن طاقتك للغد';

  @override
  String get homeDrawerLateNightGreeting2 => 'تأخر الوقت';

  @override
  String get homeDrawerLateNightSub2 => 'تمنى لليوم ليلة سعيدة';

  @override
  String get dialogCancel => 'إلغاء';

  @override
  String get dialogConfirm => 'تأكيد';

  @override
  String get dialogOk => 'حسناً';

  @override
  String get dialogLoading => 'جارٍ التحميل';

  @override
  String get dialogPleaseWait => 'يرجى الانتظار...';

  @override
  String get webviewDownloading => 'جارٍ التنزيل، يرجى الانتظار...';

  @override
  String get webviewDownloadStarted => 'بدأ التنزيل...';

  @override
  String get webviewImageSaved => 'تم حفظ الصورة في المعرض';

  @override
  String get webviewFileSavedDownloads => 'تم حفظ الملف في التنزيلات';

  @override
  String webviewFileSaved(Object fileName) {
    return 'تم تنزيل الملف: $fileName';
  }

  @override
  String get webviewDownloadFailed => 'فشل التنزيل';

  @override
  String get webviewBrowse => 'متصفح الويب';

  @override
  String get webviewRefresh => 'تحديث';

  @override
  String get webviewLoadFailed => 'فشل تحميل الصفحة';

  @override
  String get webviewUnknownError => 'خطأ غير معروف';

  @override
  String get webviewReload => 'إعادة التحميل';

  @override
  String get openclawBaseUrlEmpty =>
      'رابط Base URL لـ OpenClaw فارغ، يرجى إعداده أولاً';

  @override
  String get openclawConnected =>
      'تم الاتصال بـ OpenClaw بنجاح، وبروتوكول Gateway سليم';

  @override
  String get openclawConnectedNoChallenge =>
      'تم الاتصال بـ OpenClaw لكن لم يُستلم التحدي، تحقق من إصدار Gateway';

  @override
  String get openclawTimeout =>
      'انتهت مهلة الاتصال بـ OpenClaw، تحقق من عنوان الخدمة والشبكة';

  @override
  String openclawFailed(Object error) {
    return 'فشل الاتصال بـ OpenClaw: $error';
  }

  @override
  String get chatHistoryExpandAll => 'توسيع كل التواريخ';

  @override
  String get chatHistoryCollapseAll => 'طي كل التواريخ';

  @override
  String chatHistoryMessageCount(Object count) {
    return '$count رسالة';
  }

  @override
  String get chatHistoryUntitled => 'محادثة بدون عنوان';

  @override
  String authContinueTaskRequires(Object permissions) {
    return 'تتطلب متابعة المهمة فقط: $permissions';
  }

  @override
  String get authSetPermissions => 'تعيين الأذونات';

  @override
  String get authPermissionsSafe => 'لا تقلق، يمكنك سحب هذه الأذونات في أي وقت';

  @override
  String get authCheckingPermissions => 'جارٍ فحص الأذونات...';

  @override
  String get authContinueTask => 'متابعة المهمة';

  @override
  String get permissionAccessibility => 'إذن إمكانية الوصول';

  @override
  String get permissionAccessibilityAndroidGui =>
      'إذن إمكانية الوصول لواجهة Android';
}
