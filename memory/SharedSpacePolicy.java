package com.memoframe.app.memory;

/** Shared client/server capability rules kept independent from screens and storage. */
public final class SharedSpacePolicy {
    public enum Role { OWNER, ADMIN, EDITOR, VIEWER }
    public enum Membership { PENDING, ACTIVE, REJECTED, REMOVED }
    public enum Action { READ, UPLOAD, DELETE_MEDIA, INVITE, CHANGE_PRIVACY, CLOSE_SPACE, REMOVE_MEMBER }

    private SharedSpacePolicy() {}

    public static boolean allows(Role role, Membership membership, Action action) {
        if (role == null || membership != Membership.ACTIVE || action == null) return false;
        if (role == Role.OWNER) return true;
        if (action == Action.READ) return true;
        if (role == Role.ADMIN) return action == Action.UPLOAD || action == Action.DELETE_MEDIA || action == Action.INVITE;
        return role == Role.EDITOR && action == Action.UPLOAD;
    }
}
