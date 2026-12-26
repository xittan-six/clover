package com.clover.custom;

/**
 * An item's glint colour, carried on the render state and then on the submit, so it
 * survives 26.1's deferred item drawing to the moment the glint render type is picked.
 * See GlintTint for why it needs carrying at all. 0 is "the normal glint".
 */
public interface GlintCarrier {
    int clover$glint();

    void clover$glint(int argb);
}
