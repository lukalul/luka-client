package dev.envoy.module.team;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Plain-Java check of the team list: a mate the server sends without a position (one close by) stays on it. */
public final class TeamRosterCheck {
    public static void main(String[] args) throws Exception {
        List<TeamState.Member> both = TeamModule.decodeRoster(roster(member(1, true), member(2, true)));
        check(both.size() == 2 && both.get(0).hasPosition() && both.get(0).x == 10 && both.get(0).z == 30, "two far mates with positions");
        TeamState.update(both);
        List<TeamState.Member> near = TeamModule.decodeRoster(roster(member(1, false), member(2, true), member(3, false)));
        check(near.size() == 3 && !near.get(0).hasPosition(), "mates without a position are still mates");
        TeamState.update(near);
        check(TeamState.members().size() == 3, "all three listed");
        check(TeamState.members().get(0).hasPosition() && TeamState.members().get(0).y == 20, "the last position is kept for a moment");
        check(!TeamState.members().get(2).hasPosition(), "one never located has none");
        Thread.sleep(3100);
        TeamState.update(TeamModule.decodeRoster(roster(member(1, false))));
        check(TeamState.members().size() == 1 && !TeamState.members().get(0).hasPosition(), "but not for long");
        TeamState.reset();
        check(TeamState.members().isEmpty(), "reset empties the list");
        System.out.println("Team roster check: near mates kept, last position carried 3 s");
    }

    private interface Writer { void to(CodedOutputStream out) throws Exception; }

    private static byte[] bytes(Writer writer) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CodedOutputStream out = CodedOutputStream.newInstance(bytes);
        writer.to(out);
        out.flush();
        return bytes.toByteArray();
    }

    private static byte[] member(final long id, final boolean located) throws Exception {
        final byte[] uuid = bytes(out -> { out.writeFixed64(1, 7); out.writeFixed64(2, id); });
        final byte[] place = bytes(out -> { out.writeString(1, "world"); out.writeDouble(2, 10); out.writeDouble(3, 20); out.writeDouble(4, 30); });
        return bytes(out -> { out.writeByteArray(1, uuid); if (located) out.writeByteArray(3, place); });
    }

    private static CodedInputStream roster(final byte[]... members) throws Exception {
        return CodedInputStream.newInstance(bytes(out -> { for (byte[] m : members) out.writeByteArray(1, m); }));
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
