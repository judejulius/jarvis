package com.jarvis.assistant.router

import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.voice.SentenceChunker
import com.jarvis.assistant.voice.SpeechChunks
import com.jarvis.assistant.voice.VoiceInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicSupportTest {
    private fun p(s: String) = FastCommandRouter.parse(s)

    @Test
    fun normalizesArabicTashkeelAlefYaTaMarbutaAndDigits() {
        assertEquals("اهلا وسهلا", Lexicon.normalizeArabic("أَهْلاً وَسَهْلاً"))
        assertEquals("علي الساعه 5 و30", Lexicon.normalizeArabic("على الساعة ٥ و٣٠"))
        assertEquals("كلمه مدرسه 1234567890", Lexicon.normalizeArabic("كَـلِمَة مَدْرَسَة ١٢٣٤٥٦٧٨٩٠"))
        assertEquals("ا ا ا ا ي ك ه", Lexicon.normalizeArabic("أ إ آ ٱ ى ک ة"))
        assertTrue(Lexicon.hasArabic("افتح يوتيوب"))
        assertFalse(Lexicon.hasArabic("open youtube"))
    }

    @Test
    fun mapsCommonArabicAppAliasesAndPolitenessPhrases() {
        assertEquals("whatsapp", Lexicon.clean("لو سمحت واتساب"))
        assertEquals("youtube", Lexicon.clean("يا جارفيس يوتيوب"))
        assertEquals("facebook", Lexicon.normalize("فيسبوك"))
        assertEquals("instagram", Lexicon.normalize("إنستجرام"))
        assertEquals("telegram", Lexicon.normalize("تيليجرام"))
        assertEquals("chrome", Lexicon.normalize("كروم"))
        assertEquals("camera", Lexicon.normalize("الكاميرا"))
        assertEquals("settings", Lexicon.normalize("الإعدادات"))
    }

    @Test
    fun opensAppsInEgyptianAndStandardArabic() {
        assertEquals(FastCommand.OpenApp("youtube"), p("افتح يوتيوب"))
        assertEquals(FastCommand.OpenApp("whatsapp"), p("لو سمحت افتح الواتساب"))
        assertEquals(FastCommand.OpenApp("facebook"), p("شغّل فيسبوك"))
        assertEquals(FastCommand.OpenApp("instagram"), p("افتحلي انستجرام"))
        assertEquals(FastCommand.OpenApp("telegram"), p("افتح تيليجرام"))
        assertEquals(FastCommand.OpenApp("chrome"), p("افتح كروم"))
        assertEquals(FastCommand.OpenCamera, p("افتح الكاميرا"))
        assertEquals(FastCommand.OpenApp("settings"), p("افتح الإعدادات"))
    }

    @Test
    fun flashlightAndDeviceControlsInArabic() {
        assertEquals(FastCommand.Flashlight(true), p("شغّل الكشاف"))
        assertEquals(FastCommand.Flashlight(true), p("ولع الفلاش"))
        assertEquals(FastCommand.Flashlight(false), p("اطفي الكشاف"))
        assertEquals(FastCommand.Flashlight(null), p("الكشاف"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("علي الصوت"))
        assertEquals(FastCommand.Volume(VolumeChange.DOWN), p("وطي الصوت"))
        assertEquals(FastCommand.Volume(VolumeChange.MUTE), p("اكتم الصوت"))
        assertEquals(FastCommand.Volume(VolumeChange.SET, 40), p("خلي الصوت ٤٠"))
        assertEquals(FastCommand.Press("back"), p("ارجع"))
        assertEquals(FastCommand.Press("home"), p("الشاشة الرئيسية"))
        assertEquals(FastCommand.Scroll("down"), p("اسكرول لتحت"))
        assertEquals(FastCommand.Screenshot, p("خد اسكرين شوت"))
        assertEquals(FastCommand.LockScreen, p("اقفل الشاشة"))
    }

    @Test
    fun callsAndDialsInArabic() {
        assertEquals(FastCommand.CallContact("ماما"), p("اتصل بماما"))
        assertEquals(FastCommand.CallContact("باسم"), p("اتصل بباسم"))
        assertEquals(FastCommand.CallContact("احمد"), p("رن على أحمد"))
        assertEquals(FastCommand.CallContact("دكتور كريم"), p("كلم دكتور كريم"))
        assertEquals(FastCommand.Dial("01012345678"), p("اتصل على ٠١٠١٢٣٤٥٦٧٨"))
        assertNull(p("اتصل بـ"))
    }

    @Test
    fun questionsTimersAlarmsAndMediaInArabic() {
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("الساعة كام"))
        assertEquals(FastCommand.Ask(QueryKind.DATE), p("النهارده كام"))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("البطارية كام"))
        assertEquals(FastCommand.SetTimer(300), p("تايمر ٥ دقايق"))
        assertEquals(FastCommand.SetTimer(1800), p("مؤقت نص ساعة"))
        assertEquals(FastCommand.SetAlarm(7, 0), p("صحيني الساعة ٧ الصبح"))
        assertEquals(FastCommand.SetAlarm(18, 30), p("اضبط المنبه الساعة ٦ ونص بالليل"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("وقف الأغاني"))
        assertEquals(FastCommand.Media(MediaAction.NEXT), p("الأغنية الجاية"))
    }

    @Test
    fun typingTappingYouTubeSearchAndModesInArabic() {
        assertEquals(FastCommand.TypeText("أهلاً بيك"), p("اكتب أهلاً بيك"))
        assertEquals(FastCommand.TapText("موافق"), p("دوس موافق"))
        assertEquals(FastCommand.PlayYouTube("عمرو دياب"), p("شغل عمرو دياب على يوتيوب"))
        assertEquals(FastCommand.WebSearch("اخبار الطقس", "google"), p("ابحث عن أخبار الطقس"))
        assertEquals(FastCommand.SetLanguage("ar"), p("اتكلم عربي"))
        assertEquals(FastCommand.SetMode(AiMode.OFFLINE), p("الوضع الأوفلاين"))
        assertNull(p("عربي"))
        assertNull(p("ايه أخبار الطقس النهارده؟"))
    }

    @Test
    fun stopCommandsAndMemoryIntentsInArabic() {
        assertTrue(VoiceInput.isStopCommand("وقف"))
        assertTrue(VoiceInput.isStopCommand("كفاية"))
        assertTrue(VoiceInput.isStopCommand("خلاص"))
        assertTrue(VoiceInput.isStopCommand("بلاش"))
        assertFalse(VoiceInput.isStopCommand("افتح يوتيوب"))

        assertEquals(
            MemoryIntent.Remember("اني بحب القهوة سادة", false),
            MemoryIntentParser.parse("افتكر اني بحب القهوة سادة"),
        )
        assertEquals(
            MemoryIntent.Forget("القهوه"),
            MemoryIntentParser.parse("انسى القهوة"),
        )
        assertEquals(MemoryIntent.ListAll, MemoryIntentParser.parse("انت فاكر ايه"))
        assertEquals(
            MemoryIntent.TeachApp("يوتي", "youtube"),
            MemoryIntentParser.parse("لما أقول يوتي افتح يوتيوب"),
        )
    }

    @Test
    fun arabicSentenceChunkingUsesArabicPunctuation() {
        val text = "أهلاً بيك يا فندم، عامل إيه النهارده؟ أتمنى تكون بخير؛ قولي تحب نعمل إيه!"
        val streamed = ArrayList<String>()
        val chunker = SentenceChunker(minLength = 10)
        text.chunked(4).forEach { streamed += chunker.feed(it) }
        chunker.flush()?.let { streamed += it }
        assertTrue(streamed.isNotEmpty())
        assertTrue(streamed.any { it.contains("؟") })
        val split = SpeechChunks.split(text, first = 40, max = 90)
        assertTrue(split.all { it.length <= 90 })
        assertTrue(split.joinToString(" ").contains("أهلاً بيك"))
    }
}
