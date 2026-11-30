package com.endsight.qol;

/** Remembers packet order without treating an unrelated ordinary title as a drop. */
final class DropPopupGate {
    private long serverAt = Long.MIN_VALUE;
    private String serverItem = "";
    static final long WINDOW = 3_000;

    void server(long now, String item) {
        // A banner following the item's packet belongs to the same popup. Keep the
        // known name so it cannot suppress a different reward arriving beside it.
        boolean samePopup = item.isBlank() && serverAt != Long.MIN_VALUE && now - serverAt < WINDOW;
        serverAt = now;
        if (!samePopup) serverItem = DropAlertRules.clean(item);
    }

    boolean recent(long now, String item) {
        return serverAt != Long.MIN_VALUE && now >= serverAt && now - serverAt < WINDOW
                && (serverItem.isEmpty() || serverItem.equals(DropAlertRules.clean(item)));
    }

    void clear() { serverAt = Long.MIN_VALUE; serverItem = ""; }
}
