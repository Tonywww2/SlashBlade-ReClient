package com.tonywww.slashbladereclient.action;

import org.jetbrains.annotations.Nullable;

/** Added to SlashBladeState: the clock that currently times this blade, or null when SlashBlade times it itself. */
public interface ClockedState {
    @Nullable
    ActionClock reclient$getClock();

    void reclient$setClock(@Nullable ActionClock clock);
}
