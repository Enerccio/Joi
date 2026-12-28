package com.github.enerccio.joi.domain.node;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The files she offered to the user ({@code offer_file}): each offer is a random id that names one file of her workspace until it expires
 * (the administrator's setting), downloaded by the user's node with its own credentials ({@code GET /api/v1/jois/{id}/offers/{offer}}).
 * Kept in memory: a restart ends the offers, and the user asks her again. Expired offers are dropped as new ones are made.
 */
public class FileOffers {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * One offer.
     *
     * @param id          the offer's id
     * @param joi         the uuid of the assistant whose workspace it is
     * @param path        the file's virtual path
     * @param privateTurn whether it was offered in a private turn (the file may be a private one, read as such)
     * @param expires     until when it can be downloaded
     */
    public record Offer(String id, String joi, String path, boolean privateTurn, Instant expires) {

        public boolean expired(Instant now) {
            return !now.isBefore(expires);
        }
    }

    private final Map<String, Offer> offers = new ConcurrentHashMap<>();

    /** A new offer of the file, valid for the hours. */
    public Offer offer(String joi, String path, boolean privateTurn, int hours, Instant now) {
        offers.values().removeIf(offer -> offer.expired(now));
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        Offer offer = new Offer(HexFormat.of().formatHex(bytes), joi, path, privateTurn, now.plusSeconds(hours * 3600L));
        offers.put(offer.id(), offer);
        return offer;
    }

    /** The offer of this assistant, null when there is none or it expired. */
    public Offer find(String joi, String id, Instant now) {
        Offer offer = id == null ? null : offers.get(id);
        if (offer == null || !offer.joi().equals(joi) || offer.expired(now)) {
            return null;
        }
        return offer;
    }
}
