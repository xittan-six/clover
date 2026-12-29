package com.clover.ask;

import com.clover.SkyBlock.Mode;

/**
 * What the answers need to know about right now: prices, what you carry and your fortune.
 * An interface so the answers can be tried against made-up prices.
 */
public interface Facts {

    /** Coins for one on the Bazaar: bought at once, sold at once, and sold by an offer. Null if it isn't sold there, or not known. */
    record Bazaar(double buy, double sell, double offer) { }

    Bazaar bazaar(String id);

    /** The cheapest Buy It Now auction: coins, 0 for none, or -1 while it is being looked up or can't be. */
    double auction(String id);

    /** Whether every auction price is already known, so asking for one looks nothing up. */
    default boolean listed() { return false; }

    /** What an NPC pays for one, or 0. */
    double npc(String id);

    /** Whether prices are still on their way. */
    boolean waiting();

    /** Why there are no prices, or "". */
    String trouble();

    long have(String id);

    long purse();

    /** Whether this profile can't trade with other players. */
    default boolean alone() { return mode() != Mode.NORMAL; }

    /** The kind of profile the answer is for. */
    Mode mode();

    /** Farming fortune with this crop, or null when it has never been seen. */
    Fortune fortune(String crop);

    record Fortune(double all, double crop, String from) {
        double total() { return all + crop; }
    }

    /** The same facts for another kind of profile, when the question names one. */
    record As(Facts of, Mode mode) implements Facts {
        @Override public Bazaar bazaar(String id) { return of.bazaar(id); }
        @Override public double auction(String id) { return of.auction(id); }
        @Override public double npc(String id) { return of.npc(id); }
        @Override public boolean waiting() { return of.waiting(); }
        @Override public String trouble() { return of.trouble(); }
        @Override public long have(String id) { return of.have(id); }
        @Override public long purse() { return of.purse(); }
        @Override public Fortune fortune(String crop) { return of.fortune(crop); }
    }

}
