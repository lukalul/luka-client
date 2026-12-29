package dev.envoy.module.team;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;
import java.util.UUID;
import dev.envoy.module.nametag.AdventureText;

public final class TeamState {
    /** How long a member without a position keeps the last one they had. */
    private static final long KEEP_MILLIS = 3000L;

    /**
     * One team mate. Servers leave the position out while the mate is near enough for the game to have the player
     * itself; it is NaN then (or for a moment the last one sent), and the player in the world says where they are.
     */
    public static final class Member {
        public final UUID uuid;
        public final double x, y, z;
        public final int markerArgb;
        public final List<AdventureText.Run> name;
        private long located;
        public boolean hasPosition() { return !Double.isNaN(x); }
        public Member(UUID uuid, double x, double y, double z, int markerArgb, List<AdventureText.Run> name) {
            this.uuid = uuid; this.x = x; this.y = y; this.z = z;
            this.markerArgb = markerArgb; this.name = name;
        }
    }

    private static volatile MemberList snapshot = MemberList.EMPTY;
    private TeamState() { }
    public static void update(List<Member> members) {
        long now = dev.envoy.net.ReplayFeed.millis();
        MemberList before = snapshot;
        Member[] next = members.toArray(new Member[members.size()]);
        for (int i = 0; i < next.length; i++) {
            Member member = next[i];
            if (member.hasPosition()) { member.located = now; continue; }
            for (Member old : before) {
                if (!old.uuid.equals(member.uuid) || !old.hasPosition() || now - old.located > KEEP_MILLIS) continue;
                next[i] = new Member(member.uuid, old.x, old.y, old.z, member.markerArgb, member.name);
                next[i].located = old.located;
                break;
            }
        }
        snapshot = new MemberList(next);
    }
    public static void reset() { snapshot = MemberList.EMPTY; }
    public static List<Member> members() { return snapshot; }

    private static final class MemberList extends AbstractList<Member> implements RandomAccess {
        static final MemberList EMPTY = new MemberList(new Member[0]);
        private final Member[] values;
        MemberList(Member[] values) { this.values = Arrays.copyOf(values, values.length); }
        @Override public Member get(int index) { return values[index]; }
        @Override public int size() { return values.length; }
    }
}
