package dev.cbui.feature.inspect;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Chooses the routine for each press: the next one in order while it runs, a random one from rest. */
public final class InspectPicker {
  /** Test aid: when set, that routine is always picked for its own kind. */
  public static volatile String tried;

  private final Random random;
  private final KindState[] states = new KindState[InspectKind.values().length];
  private InspectMove last;

  public InspectPicker(Random random) {
    this.random = random;
  }

  /** The routine for this press, or null when the kind has none. */
  public InspectMove next(InspectKind kind, boolean going) {
    if (kind == null) return null;
    KindState state = state(kind);
    if (state.normals.length == 0 && state.rare == null) return null;
    String name = tried;
    if (name != null) {
      InspectMove forced = InspectMove.named(name);
      if (forced != null && forced.kind() == kind) {
        last = forced;
        return forced;
      }
    }
    boolean same = last != null && last.kind() == kind;
    if (going && same) {
      if (state.normals.length == 0) {
        last = state.rare;
        return state.rare;
      }
      if (state.rare != null && !last.rare() && random.nextInt(15) == 0) {
        last = state.rare;
        return state.rare;
      }
      InspectMove pick;
      if (last.rare()) pick = state.normals[0];
      else pick = state.normals[(indexOf(state.normals, last) + 1) % state.normals.length];
      last = pick;
      return pick;
    }
    if (state.rare != null && state.rare != last && random.nextInt(15) == 0) {
      last = state.rare;
      return state.rare;
    }
    if (state.normals.length == 0) {
      last = state.rare;
      return state.rare;
    }
    InspectMove pick;
    if (state.normals.length == 1) {
      pick = state.normals[0];
      if (pick == last && state.rare != null && state.rare != last) pick = state.rare;
    } else {
      do {
        pick = state.normals[random.nextInt(state.normals.length)];
      } while (pick == last);
    }
    last = pick;
    return pick;
  }

  private KindState state(InspectKind kind) {
    int index = kind.ordinal();
    KindState state = states[index];
    if (state == null) {
      List<InspectMove> normals = new ArrayList<>();
      InspectMove rare = null;
      for (InspectMove move : InspectMove.of(kind)) {
        if (move.rare()) rare = move;
        else normals.add(move);
      }
      state = new KindState(normals.toArray(new InspectMove[0]), rare);
      states[index] = state;
    }
    return state;
  }

  private static int indexOf(InspectMove[] moves, InspectMove move) {
    for (int i = 0; i < moves.length; i++) if (moves[i] == move) return i;
    return -1;
  }

  private static final class KindState {
    final InspectMove[] normals;
    final InspectMove rare;

    KindState(InspectMove[] normals, InspectMove rare) {
      this.normals = normals;
      this.rare = rare;
    }
  }
}
