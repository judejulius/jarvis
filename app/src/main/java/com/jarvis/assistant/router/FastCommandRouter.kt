package com.jarvis.assistant.router

import com.jarvis.assistant.ai.AiMode

/**
 * The fast path: recognises simple phone commands in English, Hinglish and Devanagari Hindi so they run in
 * milliseconds without a language model. Anything it does not recognise returns null and goes to the model as before.
 */
object FastCommandRouter {
    private const val MAX_WORDS = 12

    private val MODE = Regex("""^(?:go |switch to |switch |use |set |turn on )?(offline|online|auto|automatic)(?: mode)?(?: on| karo| kar do| kar de| chalu karo)?$""")
    private val MODE_AR = Regex("""^(?:حول الي |حول ل|فعل |شغل |استخدم |خليه |روح ل)?(?:ال)?وضع (?:ال)?(اوفلاين|اوف لاين|اونلاين|اون لاين|تلقائي|التلقائي|اوتوماتيك)$|^(?:الوضع |خليه )?(اوفلاين|اوف لاين|اونلاين|اون لاين|تلقائي|التلقائي|اوتوماتيك)$""")
    private val LANG_VERBS = setOf("speak", "listen", "talk", "understand", "reply", "bolo", "suno", "samjho")
    private val LANG = Regex("""^(?:please )?(?:(?:speak|listen|talk|understand|reply|bolo|suno|samjho)(?: to me)?(?: in| me| mein)? )?(hindi|hinglish|english)(?: mode)?(?: me| mein| on| karo| kar do| suno| samjho| bolo)*$""")
    private val LANG_AR = Regex("""^(?:(?:اتكلم|تكلم|تحدث|رد|جاوب|اسمع|اسمعني|افهم|حول|غير)(?: لي| معايا| عليا)?(?: ب| بال| ل| الي| في)? ?|(?:ال)?(?:لغه|وضع) (?:ال)?)(عربي|عربيه|مصري|مصريه|انجليزي|انجليزيه|هندي|هنديه)$""")

    private val BACK = Regex("""^(?:go |press |navigate |take me )?back(?: button| karo| kar do| jao| chalo| ja)?$|^(?:peeche|piche|wapas|vapas)(?: jao| ja| chalo| karo| kar do)?$|^(?:ارجع|رجوع|للخلف|ارجع لورا|رجعني|ارجع خطوه|ورا)$""")
    private val HOME = Regex("""^(?:go |press |take me |navigate |show )?(?:to )?(?:the )?home(?: screen| button| page)?(?: par| pe)?(?: jao| ja| chalo| karo| kar do| dikhao)?$|^(?:الشاشه الرئيسيه|الرئيسيه|روح للرئيسيه|ارجع للرئيسيه|افتح الرئيسيه|الهوم|زرار الهوم)$""")
    private val RECENTS = Regex("""^(?:open |show |go to )?(?:the )?(?:recent apps?|recents?|app switcher)(?: kholo| dikhao| karo)?$|^(?:التطبيقات الاخيره|التطبيقات المفتوحه|البرامج المفتوحه|اخر التطبيقات|افتح التطبيقات الاخيره)$""")
    private val NOTIFICATIONS = Regex("""^(?:open |show |pull down |check )?(?:the )?(?:my )?notifications?(?: panel| shade| bar| drawer)?(?: kholo| dikhao| dikha do| karo)?$|^(?:الاشعارات|افتح الاشعارات|وريني الاشعارات|نزل الاشعارات|شوف الاشعارات)$""")
    private val QUICK_SETTINGS = Regex("""^(?:open |show |pull down )?(?:the )?quick settings?(?: panel)?(?: kholo| dikhao)?$|^(?:الاعدادات السريعه|افتح الاعدادات السريعه|نزل الاعدادات السريعه)$""")
    private val SCREENSHOT = Regex("""^(?:take |capture |grab )?(?:a )?(?:screenshot|screen shot|screen capture)(?: lo| le| karo| kar do| lena)?$|^(?:خد |اعمل |صور )?(?:اسكرين شوت|سكرين شوت|اسكرينشوت|سكرينشوت|لقطه شاشه|لقطه للشاشه|تصوير الشاشه)$""")
    private val LOCK = Regex("""^lock(?: the)?(?: phone| screen| device| mobile)?(?: karo| kar do)?$|^(?:phone|screen) lock(?: karo| kar do)?$|^(?:اقفل|قفل) (?:ال)?(?:شاشه|موبايل|تليفون|جهاز|هاتف)$""")

    private val SCROLL_TRIGGERS = setOf("scroll", "swipe", "اسكرول", "سكرول", "مرر", "حرك", "اسحب", "اطلع", "انزل")
    private val SCROLL_AR_DIRS = setOf("فوق", "لفوق", "تحت", "لتحت", "يمين", "ليمين", "شمال", "لشمال", "يسار", "ليسار")
    private val SCROLL_OK = setOf(
        "scroll", "swipe", "down", "up", "left", "right", "neeche", "niche", "upar", "oopar", "karo", "kar", "do",
        "the", "page", "screen", "a", "little", "bit", "thoda", "aur", "more", "ko",
        "اسكرول", "سكرول", "مرر", "حرك", "اسحب", "اطلع", "انزل", "فوق", "لفوق", "تحت", "لتحت",
        "يمين", "ليمين", "شمال", "لشمال", "يسار", "ليسار", "شويه", "كمان", "الشاشه", "الصفحه", "شاشه", "صفحه",
    )

    private val VOLUME_WORDS = setOf("volume", "awaaz", "sound", "aawaz", "awaz", "الصوت", "صوت", "الفوليوم", "فوليوم")
    private val UP_WORDS = setOf("up", "increase", "raise", "louder", "higher", "badhao", "badha", "zyada", "jyada", "full", "max", "maximum", "علي", "اعلي", "ارفع", "زود", "كبر", "عالي", "فول", "اقصي", "للاخر")
    private val DOWN_WORDS = setOf("down", "decrease", "lower", "reduce", "quieter", "softer", "kam", "ghatao", "ghata", "low", "min", "minimum", "وطي", "نزل", "قلل", "اخفض", "واطي", "هادي")

    private val TORCH_WORDS = setOf("flashlight", "torch", "flash", "tourch", "tarch", "flashlite", "كشاف", "الكشاف", "فلاش", "الفلاش", "فلاشلايت", "الفلاشلايت", "تورش", "التورش")
    private val ON_WORDS = setOf("on", "enable", "jalao", "jala", "chalu", "start", "shuru", "laga", "lagao", "activate", "شغل", "ولع", "افتح", "فعل", "نور")
    private val OFF_WORDS = setOf("off", "disable", "band", "bujhao", "bujha", "stop", "shut", "deactivate", "اطفي", "اطفئ", "طفي", "اقفل", "قفل", "الغي", "عطل", "وقف")

    private val MUSIC_WORDS = setOf("music", "song", "songs", "gaana", "gana", "gaane", "audio", "track", "tune", "موسيقي", "الموسيقي", "مزيكا", "المزيكا", "اغنيه", "الاغنيه", "اغاني", "الاغاني", "تراك", "التراك")
    private val MEDIA_FILLER = setOf("the", "some", "my", "karo", "kar", "do", "de", "ek", "ko", "شويه", "من", "فضلك", "تاني", "دي", "ده", "اللي")
    private val PLAY_WORDS = setOf("play", "resume", "start", "bajao", "baja", "chalao", "chala", "laga", "lagao", "shuru", "شغل", "كمل", "ابدا")
    private val PAUSE_WORDS = setOf("pause", "stop", "roko", "ruko", "band", "rok", "وقف", "اوقف", "وقفه", "وقفي", "اقفل", "بوز", "هدي")
    private val NEXT_WORDS = setOf("next", "skip", "agla", "agle", "aage", "التالي", "التاليه", "الجاي", "الجايه", "بعده", "بعدها", "قدام", "فوت")
    private val PREV_WORDS = setOf("previous", "prev", "pichla", "pichle", "pichhla", "last", "السابق", "السابقه", "قبله", "قبلها", "فات", "فاتت")

    private val TIME = Regex("""^(?:what(?: s|s| is)? the time(?: now| right now)?|what time is it(?: now| right now)?|tell me the time|current time|time kya hai|time kya hua hai|time kitna hua hai|kitne baje hain?|time batao|time bata do|الساعه كام(?: دلوقتي)?|كام الساعه(?: دلوقتي)?|الساعه كم|كم الساعه|الوقت كام|قولي الساعه(?: كام)?|الوقت ايه)$""")
    private val DATE = Regex("""^(?:what(?: s|s| is)? (?:the )?(?:date|day)(?: today| is it)?|what day is it(?: today)?|today s date|todays date|aaj (?:ki )?date(?: kya hai)?|aaj kya date hai|aaj kaun sa din hai|aaj konsa din hai|date kya hai|which day is it|النهارده كام|تاريخ النهارده(?: ايه| كام)?|التاريخ كام|التاريخ ايه|تاريخ اليوم(?: ايه| كام)?|النهارده يوم ايه|اليوم ايه|النهارده ايه في الشهر)$""")
    private val BATTERY = Regex("""^(?:what(?: s|s| is)? (?:the )?battery(?: level| percentage| percent)?|how much battery(?: is left| do i have| left)?|battery (?:level|percentage|percent|status)|battery kitni (?:hai|hain|bachi hai)|battery kitna hai|battery kitne percent hai|البطاريه كام(?: في الميه)?|شحن البطاريه(?: كام)?|نسبه البطاريه(?: كام)?|البطاريه فيها كام|فاضل كام بطاريه)$""")

    private val DURATION = Regex("""(\d+)\s*(seconds?|secs?|minutes?|mins?|minat|hours?|hrs?|ghanta|ghante|ghantey|ثانيه|ثواني|دقيقه|دقايق|دقائق|ساعه|ساعات)""")
    private val CLOCK = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|bje|صباحا|مساء|الصبح|بالليل|بليل)?(?=\s|$)""")
    private val DIAL_A = Regex("""^(?:call|dial|phone|اتصل\s+(?:علي\s+|ل|ب\s*)|رن\s+علي\s+|كلم\s+|اطلب\s+)(\+?[\d\s]{6,18})(?: karo| kar do)?$""")
    private val DIAL_B = Regex("""^(\+?[\d\s]{6,18}) ko (?:call|phone|dial)(?: karo| kar do)?$""")

    private val CALL_A = Regex("""^(?:make a call to|place a call to|give a call to|call|phone|ring|dial) (.+)$""")
    private val CALL_B = Regex("""^(.+?) ko (?:call|phone|dial)(?: karo| kar do| lagao| laga do| kijiye| kar de)?$|^(.+?) ko (?:phone|call) (?:lagao|laga do|karo|kar do)$""")
    private val CALL_AR = Regex("""^(?:اتصل\s+(?:علي\s+|ل|ب\s*)|رن\s+علي\s+|(?:كلم|اطلب)\s+)(.+)$""")
    private val NOT_A_NAME = setOf(
        "me", "him", "her", "them", "us", "back", "again", "it", "someone", "somebody", "anyone", "a", "the", "number", "now", "later",
        "تاني", "دلوقتي", "بعدين", "حد", "اي", "رقم", "الرقم", "نفسي", "نفسك", "عليا", "بي", "بيه", "بيها",
    )

    private val PAGES = linkedMapOf(
        "wifi" to "wifi", "wi fi" to "wifi", "واي فاي" to "wifi", "الواي فاي" to "wifi", "وايفاي" to "wifi",
        "bluetooth" to "bluetooth", "بلوتوث" to "bluetooth", "البلوتوث" to "bluetooth",
        "battery" to "battery", "بطاريه" to "battery", "البطاريه" to "battery",
        "display" to "display", "brightness" to "display", "الشاشه" to "display", "السطوع" to "display",
        "sound" to "sound", "الصوت" to "sound",
        "location" to "location", "gps" to "location", "الموقع" to "location", "اللوكيشن" to "location", "جي بي اس" to "location",
        "airplane" to "airplane", "flight" to "airplane", "وضع الطيران" to "airplane", "الطيران" to "airplane",
        "hotspot" to "hotspot", "نقطه الاتصال" to "hotspot", "هوتسبوت" to "hotspot", "هوت سبوت" to "hotspot",
        "mobile data" to "data", "data" to "data", "بيانات الهاتف" to "data", "الداتا" to "data", "البيانات" to "data",
        "apps" to "apps", "التطبيقات" to "apps",
        "storage" to "storage", "التخزين" to "storage", "المساحه" to "storage",
        "accessibility" to "accessibility", "امكانيه الوصول" to "accessibility",
        "developer" to "developer", "المطور" to "developer",
        "notification" to "notification", "الاشعارات" to "notification",
        "date" to "date", "التاريخ" to "date",
        "language" to "language", "اللغه" to "language",
    )
    private val TOGGLE_PAGES = setOf("wifi", "bluetooth", "airplane", "hotspot", "data", "location")
    private val TOGGLE_OK = setOf(
        "turn", "switch", "on", "off", "enable", "disable", "the", "wifi", "wi", "fi", "bluetooth", "airplane",
        "flight", "mode", "hotspot", "mobile", "data", "location", "gps", "karo", "kar", "do", "chalu", "band",
        "shuru", "kholo",
        "شغل", "افتح", "فعل", "اطفي", "اطفئ", "طفي", "اقفل", "قفل", "الغي", "عطل", "وقف",
        "واي", "فاي", "الواي", "وايفاي", "بلوتوث", "البلوتوث", "وضع", "الطيران", "نقطه", "الاتصال",
        "هوتسبوت", "هوت", "سبوت", "بيانات", "الهاتف", "الداتا", "البيانات", "الموقع", "اللوكيشن", "جي", "بي", "اس",
    )

    private val RUNTIME_DOWNLOAD = Regex("""^(?:download|install|get|set up|setup) (?:the )?(?:offline|local|on device|ondevice) (?:model|ai|brain)$""")
    private val RUNTIME_STATUS = Regex("""^(?:is )?(?:the )?(?:offline|local|on device|ondevice) (?:model|ai|brain) (?:status|running|ready|working)$|^(?:offline|local|on device|ondevice) (?:model|ai|brain) status$""")

    private val CAMERA = Regex("""^(?:(?:open |launch |start )?(?:the )?camera(?: app)?(?: kholo| open karo| chalao| chalu karo)?|(?:افتح|افتحلي|شغل|شغلي|صور ب) camera)$""")

    private val YT_A = Regex("""^(?:open |launch |start )?youtube(?: app)? (?:and |then |aur )?(?:play|watch|chalao|bajao) (.+)$""")
    private val YT_B = Regex("""^(?:play|watch) (.+?) (?:on|in|from) youtube$""")
    private val YT_C = Regex("""^youtube (?:par|pe|me|mein) (.+?) (?:chalao|bajao|play karo|laga do|chala do|baja do|lagao|dikhao)$""")
    private val YT_D = Regex("""^(.+?) youtube (?:par|pe|me|mein) (?:chalao|bajao|play karo|laga do|chala do|baja do|lagao)$|^(.+?) (?:chalao|bajao) youtube (?:par|pe|me|mein)$""")
    private val YT_AR_A = Regex("""^(?:افتح |شغل )?youtube (?:و ?شغل |واسمع |شغل |هات )(.+)$""")
    private val YT_AR_B = Regex("""^(?:شغل|اسمع|اتفرج علي|هات) (.+?) (?:علي|في|من) youtube$""")
    private val YT_AR_C = Regex("""^علي youtube (?:شغل|هات) (.+)$""")

    private val SEARCH_PREFIX_SITE = Regex("""^(youtube|google) (?:par|pe|me|mein|on|in) (?:search )?(.+?)(?: search karo| search kar do| dhundo| dhoondo)?$""")
    private val SEARCH_AR_PREFIX_SITE = Regex("""^(?:ابحث|دور|فتش) (?:علي|في) (youtube|google) (?:عن |علي )?(.+)$""")
    private val SEARCH_A = Regex("""^(?:search|google|look up|dhundo|dhoondo|khojo)(?: for)? (.+)$""")
    private val SEARCH_AR_A = Regex("""^(?:ابحث عن|ابحث علي|دور علي|دور عن|فتش عن|جوجل علي) (.+)$""")
    private val SEARCH_B = Regex("""^(.+?) (?:search karo|search kar do|search kar|dhundo|dhoondo|khojo|google karo|google kar do)$""")
    private val SEARCH_SITE = Regex("""^(.+?) (?:on|in|par|pe|me|mein|علي|في) (google|youtube)(?: search)?$""")
    private val IN_APP_WORDS = setOf("spotify", "amazon", "flipkart", "zomato", "swiggy", "instagram", "whatsapp", "telegram", "facebook", "twitter", "netflix", "hotstar", "gmail", "maps", "paytm", "phonepe", "uber", "ola", "messenger")

    private val TYPE_RAW = Regex("""^[^\p{L}\p{N}]*(?:(?:hey|ok|okay)\s+jarvis[^\p{L}\p{N}]*)?(?:(?:يا\s+)?(?:جارفيس|جرفس)[^\p{L}\p{N}]*)?(?:please\s+|لو\s+سمحت\s+)?(?:type|اكتب)\s+(.+?)[\s.؟!]*$""", RegexOption.IGNORE_CASE)
    private val TAP_A = Regex("""^(?:tap|click|press|touch|select|dabao|dabana)(?: on)?(?: the)? (.{1,30}?)(?: button| option| icon| tab)?$""")
    private val TAP_B = Regex("""^(.{1,30}?) (?:dabao|dabana|dabaiye|click karo|tap karo|press karo)$""")
    private val TAP_AR = Regex("""^(?:دوس|اضغط|تك|اختار)(?: علي)?(?: زرار| زر| ايقونه)? (.{1,30}?)$""")
    private val TAP_GENERIC = setOf("it", "this", "that", "screen", "anywhere", "here", "there", "something", "عليه", "عليها", "ده", "دي", "الشاشه", "هنا", "هناك", "حاجه", "زرار")

    private val OPEN_A = Regex("""^(?:open|launch|start|run|go to|switch to|kholo)(?: karo| up)?(?: the)? (.+?)(?: app| application| ko)?$""")
    private val OPEN_B = Regex("""^(.+?)(?: app| application)? (?:kholo|khol do|khol de|kholna|khol dena|chalao|chala do|chalu karo|chalu kar do|open karo|open kar do|launch karo|start karo|dikhao|dikha do)$""")
    private val OPEN_AR_A = Regex("""^(?:افتح|افتحلي|ادخل علي|روح ل|شغل تطبيق|شغل برنامج)(?: تطبيق| برنامج| ابليكيشن)? (.+)$""")
    private val OPEN_AR_B = Regex("""^(?:تطبيق|برنامج) (.+?) افتح$""")
    private val OPEN_AR_SHAGHAL = Regex("""^شغل (.+)$""")
    private val AR_AND_VERB = Regex("""\sو(?:افتح|شغل|ابعت|دور|ابحث|اتصل|كلم|اضغط|دوس|اكتب|انزل|اطلع)(?=\s|$)""")
    private val ON_SCREEN = setOf(
        "first", "second", "third", "fourth", "fifth", "last", "next", "previous", "top",
        "video", "videos", "result", "results", "link", "links", "song", "post", "message", "chat", "email", "article", "pehla", "pehli",
        "اول", "الاول", "تاني", "التاني", "تالت", "التالت", "الاخير", "فيديو", "الفيديو", "فيديوهات",
        "نتيجه", "نتايج", "نتائج", "لينك", "رابط", "اغنيه", "بوست", "رساله",
    )
    private val OPEN_BLOCKED = setOf("it", "this", "that", "something", "anything", "a", "an", "one", "up", "ده", "دي", "حاجه")

    /** Returns the command if [raw] is a complete simple command, otherwise null. */
    fun parse(raw: String): FastCommand? {
        val t = Lexicon.clean(raw)
        if (t.isEmpty()) return null
        GuideTopic.parse(t)?.let { return it }
        val words = t.split(' ')
        if (words.size > MAX_WORDS) return null
        // Several actions in one request go to phone control as a whole. "Open YouTube and play X" is the one two-step
        // request done directly.
        when (MultiStep.count(raw)) {
            1 -> Unit
            2 -> return playYouTube(t)
            else -> return null
        }
        return mode(t) ?: language(t, words) ?: runtime(t)
            ?: press(t) ?: screenshotOrLock(t) ?: scroll(words)
            ?: volume(t, words) ?: flashlight(words) ?: media(words)
            ?: query(t) ?: timerOrAlarm(t, words) ?: dial(t) ?: callContact(t)
            ?: settingsPage(t, words) ?: camera(t)
            ?: playYouTube(t)
            ?: open(t)
            ?: search(t)
            ?: typeText(raw) ?: tap(t)
    }

    private fun mode(t: String): FastCommand? {
        MODE.matchEntire(t)?.let { m ->
            val explicit = "mode" in t || t.startsWith("go ") || t.startsWith("switch") || t.startsWith("use ") ||
                t.startsWith("set ") || "karo" in t || "kar do" in t
            if (!explicit) return null
            return FastCommand.SetMode(if (m.groupValues[1].startsWith("auto")) AiMode.AUTO else AiMode.parse(m.groupValues[1]))
        }
        val ar = MODE_AR.matchEntire(t) ?: return null
        val explicit = "وضع" in t || "خليه" in t || "حول" in t || "فعل" in t || "شغل" in t || "استخدم" in t || "روح" in t
        if (!explicit) return null
        val kind = ar.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
        return FastCommand.SetMode(when {
            "اوف" in kind -> AiMode.OFFLINE
            "اون" in kind -> AiMode.ONLINE
            else -> AiMode.AUTO
        })
    }

    private fun runtime(t: String): FastCommand? = when {
        RUNTIME_DOWNLOAD.matches(t) -> FastCommand.RuntimeControl(RuntimeAction.DOWNLOAD)
        RUNTIME_STATUS.matches(t) -> FastCommand.RuntimeControl(RuntimeAction.STATUS)
        else -> null
    }

    private fun language(t: String, words: List<String>): FastCommand? {
        LANG.matchEntire(t)?.let { m ->
            if (words.size == 1) return null
            // Only an explicit request switches: "hindi mode", "speak in english", "hindi mein bolo". A bare "hindi mein"
            // heard inside other speech must not change how Jarvis listens.
            val explicit = "mode" in words || words.first() in LANG_VERBS || words.drop(1).any { it in LANG_VERBS || it == "karo" }
            if (!explicit) return null
            return FastCommand.SetLanguage(if (m.groupValues[1] == "english") "en" else "hi")
        }
        val ar = LANG_AR.matchEntire(t) ?: return null
        if (words.size == 1) return null
        val target = ar.groupValues[1]
        return FastCommand.SetLanguage(when {
            target.startsWith("انجليز") -> "en"
            target.startsWith("هند") -> "hi"
            else -> "ar"
        })
    }

    private fun press(t: String): FastCommand? = when {
        BACK.matches(t) -> FastCommand.Press("back")
        HOME.matches(t) -> FastCommand.Press("home")
        RECENTS.matches(t) -> FastCommand.Press("recents")
        NOTIFICATIONS.matches(t) -> FastCommand.Press("notifications")
        QUICK_SETTINGS.matches(t) -> FastCommand.Press("quick_settings")
        else -> null
    }

    private fun screenshotOrLock(t: String): FastCommand? = when {
        SCREENSHOT.matches(t) -> FastCommand.Screenshot
        LOCK.matches(t) -> FastCommand.LockScreen
        else -> null
    }

    private fun scroll(words: List<String>): FastCommand? {
        if (words.size > 6 || words.none { it in SCROLL_TRIGGERS }) return null
        if (words.any { it !in SCROLL_OK }) return null
        if (("اطلع" in words || "انزل" in words) && words.none { it in SCROLL_AR_DIRS }) return null
        val dir = when {
            words.any { it in setOf("up", "upar", "oopar", "فوق", "لفوق") } -> "up"
            words.any { it in setOf("left", "شمال", "لشمال", "يسار", "ليسار") } -> "left"
            words.any { it in setOf("right", "يمين", "ليمين") } -> "right"
            else -> "down"
        }
        return FastCommand.Scroll(dir)
    }

    private fun volume(t: String, words: List<String>): FastCommand? {
        when (t) {
            "mute", "mute karo", "mute kar do", "silent", "silent karo", "silent kar do", "mute phone", "mute the phone",
            "اكتم", "اكتم الصوت", "كتم", "كتم الصوت", "صامت", "خليه صامت", "حطه صامت", "الصوت صامت" ->
                return FastCommand.Volume(VolumeChange.MUTE)
            "unmute", "unmute karo", "unmute kar do",
            "الغي الصامت", "شيل الصامت", "رجع الصوت", "فك الكتم", "الغي الكتم" ->
                return FastCommand.Volume(VolumeChange.UNMUTE)
            "louder" -> return FastCommand.Volume(VolumeChange.UP)
            "quieter" -> return FastCommand.Volume(VolumeChange.DOWN)
        }
        if (words.none { it in VOLUME_WORDS }) return null
        val number = Regex("""\b(\d{1,3})\b""").find(t)?.groupValues?.get(1)?.toIntOrNull()
        if (number != null) return FastCommand.Volume(VolumeChange.SET, number.coerceIn(0, 100))
        return when {
            words.any { it in UP_WORDS } -> FastCommand.Volume(VolumeChange.UP)
            words.any { it in DOWN_WORDS } -> FastCommand.Volume(VolumeChange.DOWN)
            else -> null
        }
    }

    private fun flashlight(words: List<String>): FastCommand? {
        if (words.size > 6 || words.none { it in TORCH_WORDS }) return null
        val on = words.any { it in ON_WORDS }
        val off = words.any { it in OFF_WORDS }
        return when {
            on && !off -> FastCommand.Flashlight(true)
            off && !on -> FastCommand.Flashlight(false)
            !on && !off -> FastCommand.Flashlight(null)
            else -> null
        }
    }

    private fun media(words: List<String>): FastCommand? {
        if (words.size > 5) return null
        val hasMusic = words.any { it in MUSIC_WORDS }
        val rest = words.filterNot { it in MUSIC_WORDS || it in MEDIA_FILLER }
        if (rest.isEmpty()) return null
        if (rest.all { it in NEXT_WORDS } && (hasMusic || words.size <= 2)) return FastCommand.Media(MediaAction.NEXT)
        if (rest.all { it in PREV_WORDS } && (hasMusic || words.size <= 2)) return FastCommand.Media(MediaAction.PREVIOUS)
        if (!hasMusic) return null
        if (rest.all { it in PAUSE_WORDS }) return FastCommand.Media(MediaAction.PAUSE)
        if (rest.all { it in PLAY_WORDS }) return FastCommand.Media(MediaAction.PLAY)
        return null
    }

    private fun query(t: String): FastCommand? = when {
        TIME.matches(t) -> FastCommand.Ask(QueryKind.TIME)
        DATE.matches(t) -> FastCommand.Ask(QueryKind.DATE)
        BATTERY.matches(t) -> FastCommand.Ask(QueryKind.BATTERY)
        else -> null
    }

    private fun durationSeconds(t: String): Int {
        var total = 0L
        for (m in DURATION.findAll(t)) {
            val n = m.groupValues[1].toLongOrNull() ?: continue
            val unit = m.groupValues[2]
            total += n * when {
                unit.startsWith("sec") || unit.startsWith("ثان") || unit == "ثواني" -> 1
                unit.startsWith("min") || unit.startsWith("دق") -> 60
                else -> 3600
            }
        }
        if (total == 0L) {
            total = when {
                Regex("""(?:^|\s)(?:نص|نصف)\s+ساعه(?=\s|$)""").containsMatchIn(t) -> 1800L
                Regex("""(?:^|\s)ربع\s+ساعه(?=\s|$)""").containsMatchIn(t) -> 900L
                Regex("""(?:^|\s)دقيقتين(?=\s|$)""").containsMatchIn(t) -> 120L
                Regex("""(?:^|\s)ساعتين(?=\s|$)""").containsMatchIn(t) -> 7200L
                Regex("""(?:^|\s)دقيقه(?=\s|$)""").containsMatchIn(t) -> 60L
                Regex("""(?:^|\s)ساعه(?=\s|$)""").containsMatchIn(t) -> 3600L
                Regex("""(?:^|\s)ثانيه(?=\s|$)""").containsMatchIn(t) -> 1L
                else -> 0L
            }
        }
        return total.coerceAtMost(24L * 3600).toInt()
    }

    private fun timerOrAlarm(t: String, words: List<String>): FastCommand? {
        val isTimer = "timer" in words || "تايمر" in words || "التايمر" in words || "مؤقت" in words || "المؤقت" in words
        val isAlarm = "alarm" in words || ("wake" in words && "me" in words) || words.any { it.startsWith("jaga") } ||
            "منبه" in words || "المنبه" in words || "صحيني" in words || "اصحيني" in words || "نبهني" in words
        if (!isTimer && !isAlarm) return null
        val seconds = durationSeconds(t)
        if (seconds > 0) return FastCommand.SetTimer(seconds)
        if (isTimer) return null
        val m = CLOCK.find(t) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        var minute = m.groupValues[2].toIntOrNull() ?: 0
        if (minute == 0 && m.groupValues[2].isEmpty()) {
            when {
                Regex("""(?:^|\s)(?:و ?نص|ونص)(?=\s|$)""").containsMatchIn(t) -> minute = 30
                Regex("""(?:^|\s)(?:و ?ربع|وربع)(?=\s|$)""").containsMatchIn(t) -> minute = 15
                Regex("""(?:^|\s)الا ربع(?=\s|$)""").containsMatchIn(t) -> {
                    minute = 45
                    if (hour > 1) hour -= 1 else if (hour == 1) hour = 12 else hour = 23
                }
            }
        }
        if (minute !in 0..59 || hour !in 0..23) return null
        val explicit = m.groupValues[3]
        val afternoon = words.any { it in setOf("shaam", "evening", "dopahar", "afternoon", "sham", "مساء", "المساء", "الضهر", "العصر", "المغرب") }
        val night = words.any { it in setOf("raat", "night", "بالليل", "بليل", "ليل", "الليل") }
        val morning = words.any { it in setOf("subah", "morning", "الصبح", "صباحا", "الفجر", "فجرا") }
        val explicitPm = explicit in setOf("pm", "مساء", "بالليل", "بليل")
        val explicitAm = explicit in setOf("am", "صباحا", "الصبح")
        val pm = explicitPm || (!explicitAm && (afternoon || night))
        if (hour <= 12) {
            if (pm && hour < 12) hour += 12
            if (!pm && hour == 12 && (explicitAm || night || morning)) hour = 0
            if (night && !pm && hour == 12) hour = 0
        }
        return FastCommand.SetAlarm(hour, minute)
    }

    private fun dial(t: String): FastCommand? {
        val m = DIAL_A.matchEntire(t) ?: DIAL_B.matchEntire(t) ?: return null
        val number = m.groupValues[1].filter { it.isDigit() || it == '+' }
        return if (number.count { it.isDigit() } >= 6) FastCommand.Dial(number) else null
    }

    private fun callContact(t: String): FastCommand? {
        val m = CALL_A.matchEntire(t) ?: CALL_B.matchEntire(t) ?: CALL_AR.matchEntire(t) ?: return null
        val name = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
        val nw = name.split(' ')
        if (name.isEmpty() || nw.size > 3 || nw.first() in NOT_A_NAME || nw.first() == "me") return null
        if (name.any { it.isDigit() }) return null
        return FastCommand.CallContact(name)
    }

    private fun settingsPage(t: String, words: List<String>): FastCommand? {
        if (words.size > 6) return null
        val page = PAGES.entries.firstOrNull { (k, _) -> " $t ".contains(" $k ") || " $t ".contains(" ${k}s ") }?.value ?: return null
        val mentionsSettings = "settings" in words || "setting" in words || "اعدادات" in words || "ضبط" in words
        if (mentionsSettings) return FastCommand.OpenSettings(page)
        if (page in TOGGLE_PAGES && words.all { it in TOGGLE_OK } && words.any { it in ON_WORDS || it in OFF_WORDS || it == "enable" || it == "disable" }) {
            return FastCommand.OpenSettings(page, toggleRequested = true)
        }
        return null
    }

    private fun camera(t: String): FastCommand? = if (CAMERA.matches(t)) FastCommand.OpenCamera else null

    private fun playYouTube(t: String): FastCommand? {
        val m = YT_A.matchEntire(t) ?: YT_B.matchEntire(t) ?: YT_C.matchEntire(t) ?: YT_D.matchEntire(t)
            ?: YT_AR_A.matchEntire(t) ?: YT_AR_B.matchEntire(t) ?: YT_AR_C.matchEntire(t) ?: return null
        val q = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
        if (q.isEmpty() || q.split(' ').size > 8) return null
        return FastCommand.PlayYouTube(q)
    }

    private fun open(t: String): FastCommand? {
        val target = (OPEN_A.matchEntire(t) ?: OPEN_B.matchEntire(t) ?: OPEN_AR_A.matchEntire(t) ?: OPEN_AR_B.matchEntire(t))
            ?.groupValues?.get(1)?.trim()
            ?: OPEN_AR_SHAGHAL.matchEntire(t)?.groupValues?.get(1)?.trim()?.takeIf { AppMatcher.isKnownName(it) }
            ?: return null
        val tw = target.split(' ')
        if (target.isEmpty() || tw.size > 4 || target in OPEN_BLOCKED) return null
        if (tw.any { it.all(Char::isDigit) }) return null
        if (" and " in " $target " || " aur " in " $target " || " و " in " $target " || AR_AND_VERB.containsMatchIn(" $target")) return null
        // "open the first video", "open that link": something on the screen, not an app.
        if (tw.any { it in ON_SCREEN }) return null
        return FastCommand.OpenApp(target)
    }

    private fun search(t: String): FastCommand? {
        SEARCH_PREFIX_SITE.matchEntire(t)?.let { m ->
            return searchOf(m.groupValues[2], m.groupValues[1])
        }
        SEARCH_AR_PREFIX_SITE.matchEntire(t)?.let { m ->
            return searchOf(m.groupValues[2], m.groupValues[1])
        }
        val q = (SEARCH_A.matchEntire(t) ?: SEARCH_B.matchEntire(t) ?: SEARCH_AR_A.matchEntire(t))?.groupValues?.get(1)?.trim() ?: return null
        SEARCH_SITE.matchEntire(q)?.let { m -> return searchOf(m.groupValues[1], m.groupValues[2]) }
        val lastWord = q.substringAfterLast(' ')
        if (lastWord in IN_APP_WORDS && q.contains(' ')) return null
        return searchOf(q, "google")
    }

    private fun searchOf(query: String, site: String): FastCommand? {
        val q = query.trim()
        if (q.isEmpty() || q.split(' ').size > 8) return null
        return FastCommand.WebSearch(q, site)
    }

    private fun typeText(raw: String): FastCommand? {
        val text = TYPE_RAW.matchEntire(raw.trim())?.groupValues?.get(1)?.trim().orEmpty()
        return if (text.isNotEmpty() && text.length <= 300) FastCommand.TypeText(text) else null
    }

    private fun tap(t: String): FastCommand? {
        val label = (TAP_A.matchEntire(t) ?: TAP_B.matchEntire(t) ?: TAP_AR.matchEntire(t))?.groupValues?.get(1)?.trim() ?: return null
        if (label.isEmpty() || label in TAP_GENERIC) return null
        return FastCommand.TapText(label)
    }
}
