package com.clover.ask;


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

    /** What an NPC pays for one, or 0. */
    double npc(String id);

    /** Whether prices are still on their way. */
    boolean waiting();

    /** Why there are no prices, or "". */
    String trouble();

    long have(String id);

    long purse();

    /** Whether this profile can't trade with other players. */
    boolean alone();

    /** Farming fortune with this crop, or null when it has never been seen. */
    Fortune fortune(String crop);

    record Fortune(double all, double crop, String from) {
        double total() { return all + crop; }
    }

}
