package tn.fss.livebid.serveur.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Horloge que les tests font avancer à la main : permet de tester l'anti-sniping, la clôture
 * et l'expiration des sessions instantanément, sans {@code Thread.sleep}. Thread-safe.
 */
public final class HorlogeManuelle extends Clock {

    private final AtomicLong millis;

    public HorlogeManuelle(long departMillis) {
        this.millis = new AtomicLong(departMillis);
    }

    public void avancerSecondes(long secondes) {
        millis.addAndGet(secondes * 1000);
    }

    public void regler(long valeurMillis) {
        millis.set(valeurMillis);
    }

    @Override
    public long millis() {
        return millis.get();
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(millis.get());
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
