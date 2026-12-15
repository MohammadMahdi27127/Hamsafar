package app.hamsafar.android.feature.calendar

/**
 * Iranian occasions catalog (Smart Calendar Phase 4) — versioned,
 * local, offline dataset.
 *
 * Occasions are GENERATED for any epoch-day range from fixed
 * Persian/Hijri month-day templates; they are never stored as user
 * events, so updating [DATASET_VERSION] later cannot corrupt or
 * delete user data (architectural update path without code changes
 * to storage).
 *
 * Honesty policy (spec): no date is invented and completeness is
 * never claimed. Every entry carries a [OccasionConfidence]:
 * - [OccasionConfidence.OFFICIAL_FIXED]: solar (Persian) dates that
 *   are exact by construction.
 * - [OccasionConfidence.OFFICIAL_LUNAR_ESTIMATED]: Iranian official
 *   holidays on lunar dates, converted with the Umalqura calendar.
 *   The official Iranian announcement may differ by one day; the UI
 *   must surface this tier instead of presenting an estimate as a
 *   confirmed holiday.
 * - [OccasionConfidence.INFORMATIONAL]: observances/commemorations
 *   that are not official holidays, likewise estimated when lunar.
 */

enum class OccasionCategory(val displayNameFa: String) {
    OFFICIAL_HOLIDAY("تعطیلات رسمی"),
    NATIONAL("مناسبت ملی"),
    RELIGIOUS("مناسبت مذهبی"),
    BIRTH("ولادت"),
    MARTYRDOM("شهادت و رحلت"),
    HISTORICAL("مناسبت تاریخی"),
    PERSONALITY("بزرگداشت چهره‌ها"),
}

enum class OccasionConfidence(val displayNameFa: String) {
    OFFICIAL_FIXED("تعطیل رسمی قطعی"),
    OFFICIAL_LUNAR_ESTIMATED("برآورد قمری — احتمال جابه‌جایی یک روز با اعلام رسمی"),
    INFORMATIONAL("اطلاع‌رسانی"),
}

data class OccasionTemplate(
    val id: String,
    val title: String,
    val description: String? = null,
    val category: OccasionCategory,
    val system: CalendarSystemId,
    val month: Int,
    val day: Int,
    val confidence: OccasionConfidence,
    val officialHoliday: Boolean = false,
    val source: String = "کاتالوگ محلی هم‌سفر",
)

data class OccasionOccurrence(
    val template: OccasionTemplate,
    val epochDay: Long,
)

object OccasionsCatalog {

    const val DATASET_VERSION = "ir-occasions-2026.1"

    private fun solar(
        id: String, title: String, month: Int, day: Int,
        category: OccasionCategory = OccasionCategory.NATIONAL,
        officialHoliday: Boolean = false,
        confidence: OccasionConfidence = OccasionConfidence.INFORMATIONAL,
        description: String? = null,
    ) = OccasionTemplate(
        id = id, title = title, description = description, category = category,
        system = CalendarSystemId.PERSIAN, month = month, day = day,
        confidence = confidence, officialHoliday = officialHoliday,
        source = "تقویم خورشیدی ثابت",
    )

    private fun lunar(
        id: String, title: String, month: Int, day: Int,
        category: OccasionCategory,
        officialHoliday: Boolean = false,
        description: String? = null,
    ) = OccasionTemplate(
        id = id, title = title, description = description, category = category,
        system = CalendarSystemId.HIJRI, month = month, day = day,
        confidence = if (officialHoliday) {
            OccasionConfidence.OFFICIAL_LUNAR_ESTIMATED
        } else {
            OccasionConfidence.INFORMATIONAL
        },
        officialHoliday = officialHoliday,
        source = "قمری ام‌القری (برآوردی)",
    )

    val templates: List<OccasionTemplate> = listOf(
        // ---- Solar fixed: Nowruz and spring (exact) ----
        solar("nowruz-1", "نوروز", 1, 1, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("nowruz-2", "تعطیلات نوروز", 1, 2, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("nowruz-3", "تعطیلات نوروز", 1, 3, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("nowruz-4", "تعطیلات نوروز", 1, 4, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("islamic-republic-day", "روز جمهوری اسلامی ایران", 1, 12, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("nature-day", "روز طبیعت (سیزده‌به‌در)", 1, 13, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("ferdowsi-day", "روز بزرگداشت فردوسی", 2, 25, OccasionCategory.PERSONALITY),
        solar("saadi-day", "روز بزرگداشت سعدی", 2, 1, OccasionCategory.PERSONALITY),
        solar("khomeini-demise", "رحلت حضرت امام خمینی (ره)", 3, 14, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("khordad-15", "قیام ۱۵ خرداد", 3, 15, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("student-day", "روز دانش‌آموز", 7, 13, OccasionCategory.NATIONAL),
        solar("student-day2", "روز دانشجو", 9, 16, OccasionCategory.NATIONAL),
        solar("hafez-day", "روز بزرگداشت حافظ", 7, 20, OccasionCategory.PERSONALITY),
        solar("rumi-day", "روز بزرگداشت مولانا", 7, 8, OccasionCategory.PERSONALITY),
        solar("mossadegh-coup", "کودتای ۲۸ مرداد ۱۳۳۲", 5, 28, OccasionCategory.HISTORICAL),
        solar("bahman-22", "پیروزی انقلاب اسلامی ایران", 11, 22, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),
        solar("oil-nationalization", "روز ملی شدن صنعت نفت", 12, 29, OccasionCategory.OFFICIAL_HOLIDAY, true, OccasionConfidence.OFFICIAL_FIXED),

        // ---- Lunar official holidays (estimated via Umalqura) ----
        lunar("tasua", "تاسوعای حسینی", 1, 9, OccasionCategory.MARTYRDOM, officialHoliday = true),
        lunar("ashura", "عاشورای حسینی", 1, 10, OccasionCategory.MARTYRDOM, officialHoliday = true),
        lunar("arbaeen", "اربعین حسینی", 2, 20, OccasionCategory.RELIGIOUS, officialHoliday = true),
        lunar("prophet-demise", "رحلت پیامبر اکرم (ص) و شهادت امام حسن مجتبی (ع)", 2, 28, OccasionCategory.MARTYRDOM, officialHoliday = true),
        lunar("prophet-birth", "ولادت پیامبر اکرم (ص)", 3, 17, OccasionCategory.BIRTH, officialHoliday = true),
        lunar("ali-birth", "ولادت حضرت علی (ع)", 7, 13, OccasionCategory.BIRTH, officialHoliday = true),
        lunar("mabahath", "بعثت پیامبر اکرم (ص)", 7, 27, OccasionCategory.RELIGIOUS, officialHoliday = true),
        lunar("ali-martyrdom", "شهادت حضرت علی (ع)", 9, 21, OccasionCategory.MARTYRDOM, officialHoliday = true),
        lunar("eid-fitr-1", "عید سعید فطر", 10, 1, OccasionCategory.RELIGIOUS, officialHoliday = true),
        lunar("eid-fitr-2", "تعطیلات عید فطر", 10, 2, OccasionCategory.OFFICIAL_HOLIDAY, officialHoliday = true),
        lunar("sadeq-martyrdom", "شهادت امام جعفر صادق (ع)", 10, 25, OccasionCategory.MARTYRDOM, officialHoliday = true),
        lunar("eid-adha", "عید سعید قربان", 12, 10, OccasionCategory.RELIGIOUS, officialHoliday = true),
        lunar("eid-ghadir", "عید سعید غدیر خم", 12, 18, OccasionCategory.RELIGIOUS, officialHoliday = true),

        // ---- Lunar observances (informational, estimated) ----
        lunar("ramadan-start", "آغاز ماه مبارک رمضان", 9, 1, OccasionCategory.RELIGIOUS),
        lunar("ali-struck", "ضربت خوردن حضرت علی (ع)", 9, 19, OccasionCategory.MARTYRDOM),
        lunar("hasan-birth", "ولادت امام حسن مجتبی (ع)", 9, 15, OccasionCategory.BIRTH),
        lunar("husayn-birth", "ولادت امام حسین (ع)", 8, 3, OccasionCategory.BIRTH),
        lunar("abbas-birth", "ولادت حضرت ابوالفضل العباس (ع)", 8, 4, OccasionCategory.BIRTH),
        lunar("fatima-martyrdom", "شهادت حضرت فاطمه زهرا (س)", 6, 3, OccasionCategory.MARTYRDOM),
        lunar("mahdi-birth", "ولادت حضرت مهدی (عج) — نیمه شعبان", 8, 15, OccasionCategory.BIRTH),
        lunar("masumeh-birth", "ولادت حضرت فاطمه معصومه (س)", 11, 1, OccasionCategory.BIRTH),
        lunar("reza-birth", "ولادت امام رضا (ع)", 11, 11, OccasionCategory.BIRTH),
        lunar("prophet-birth-sunni", "ولادت پیامبر اکرم (ص) — روایت اهل سنت", 3, 12, OccasionCategory.BIRTH),
    )

    /** All occurrences in [fromEpochDay]..[toEpochDay], sorted by day then title. */
    fun occurrencesBetween(fromEpochDay: Long, toEpochDay: Long): List<OccasionOccurrence> {
        if (toEpochDay < fromEpochDay) return emptyList()
        val out = ArrayList<OccasionOccurrence>()
        for (template in templates) {
            val fromYear = CalendarConversions.fromEpochDay(fromEpochDay, template.system).year - 1
            val toYear = CalendarConversions.fromEpochDay(toEpochDay, template.system).year + 1
            for (year in fromYear..toYear) {
                if (!CalendarConversions.isValid(template.system, year, template.month, template.day)) continue
                val day = CalendarConversions.toEpochDay(template.system, year, template.month, template.day)
                if (day in fromEpochDay..toEpochDay) out.add(OccasionOccurrence(template, day))
            }
        }
        return out.sortedWith(compareBy({ it.epochDay }, { it.template.title }))
    }

    fun holidaysBetween(fromEpochDay: Long, toEpochDay: Long): List<OccasionOccurrence> =
        occurrencesBetween(fromEpochDay, toEpochDay).filter { it.template.officialHoliday }

    /** Next [limit] occasions on/after [fromEpochDay] (searches up to ~2 years ahead). */
    fun upcoming(fromEpochDay: Long, limit: Int = 10, includeInformational: Boolean = true): List<OccasionOccurrence> {
        val raw = occurrencesBetween(fromEpochDay, fromEpochDay + 730)
            .filter { includeInformational || it.template.confidence != OccasionConfidence.INFORMATIONAL }
        return raw.take(limit)
    }
}
