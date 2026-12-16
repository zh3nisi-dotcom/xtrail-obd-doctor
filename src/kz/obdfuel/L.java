package kz.obdfuel;

/**
 * Minimal localization: every user-visible string is written inline in three languages.
 * Pure Java (no Android), so the analysis engine and its tests use it too.
 * Default language is English.
 */
public final class L {
    private L() { }

    public static final String EN = "en", RU = "ru", KK = "kk";

    /** Current UI language: "en" (default), "ru" or "kk". */
    public static volatile String lang = EN;

    /** Pick the string for the current language. Arguments are in the order ru, en, kk. */
    public static String tr(String ru, String en, String kk) {
        if (RU.equals(lang)) return ru;
        if (KK.equals(lang)) return kk;
        return en;
    }

    /** tr() + String.format with Locale.US (decimal point). */
    public static String trf(String ru, String en, String kk, Object... args) {
        return String.format(java.util.Locale.US, tr(ru, en, kk), args);
    }

    public static String name(String code) {
        if (RU.equals(code)) return "Русский";
        if (KK.equals(code)) return "Қазақша";
        return "English";
    }
}
