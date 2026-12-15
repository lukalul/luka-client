package dev.customcolors.cit;

/** Implemented by item stacks (through the CcItemStackState mixin). */
public interface CitHolder {
    CitState customcolors$cit();

    void customcolors$cit(CitState state);
}
