package com.xiaofusu.modmind.ai.path;

/**
 * Immutable cancellation token carried by a path request. Role, Tactic and
 * event context epochs are supplied by their owning services; mode and
 * consumer epochs remain available for attack/safety override owners.
 */
public record PathEpoch(int role, int tactic, int mode, int consumer) {
    public static final PathEpoch NONE = new PathEpoch(0, 0, 0, 0);

    public PathEpoch withRole(int roleEpoch) {
        return roleEpoch == this.role ? this : new PathEpoch(roleEpoch, this.tactic, this.mode, this.consumer);
    }

    public PathEpoch withTactic(int tacticEpoch) {
        return tacticEpoch == this.tactic ? this : new PathEpoch(this.role, tacticEpoch, this.mode, this.consumer);
    }

    public PathEpoch withMode(int modeEpoch) {
        return modeEpoch == this.mode ? this : new PathEpoch(this.role, this.tactic, modeEpoch, this.consumer);
    }

    public PathEpoch withConsumer(int consumerEpoch) {
        return consumerEpoch == this.consumer
                ? this
                : new PathEpoch(this.role, this.tactic, this.mode, consumerEpoch);
    }

    public long signature() {
        return 31L * (31L * (31L * this.role + this.tactic) + this.mode) + this.consumer;
    }
}
