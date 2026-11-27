package tn.fss.livebid.client.ihm;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Mise en forme française des montants, durées et heures. Utilisé sur le thread JavaFX. */
public final class Formats {

    private static final DecimalFormat MONTANT;
    private static final DateTimeFormatter HEURE =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    static {
        DecimalFormatSymbols symboles = DecimalFormatSymbols.getInstance(Locale.FRANCE);
        symboles.setGroupingSeparator(' ');
        MONTANT = new DecimalFormat("#,##0.###", symboles); // 1 250,5
    }

    private Formats() {
    }

    /** « 1 250,5 TND », ou « — » si absent. */
    public static String montant(BigDecimal montant) {
        return montant == null ? "—" : MONTANT.format(montant) + " TND";
    }

    /** Lit un montant saisi : accepte « 125 », « 125,5 » ou « 125.5 ». */
    public static BigDecimal lireMontant(String texte) {
        return new BigDecimal(texte.strip().replace(" ", "").replace(',', '.'));
    }

    /** « 01:05 », « 1:02:03 », ou « terminée ». */
    public static String tempsRestant(long millis) {
        if (millis <= 0) {
            return "terminée";
        }
        long secondes = (millis + 999) / 1000;
        long h = secondes / 3600;
        long m = (secondes % 3600) / 60;
        long s = secondes % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    public static String heure(long epochMillis) {
        return HEURE.format(Instant.ofEpochMilli(epochMillis));
    }
}
