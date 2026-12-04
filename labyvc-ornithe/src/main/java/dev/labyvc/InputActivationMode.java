package dev.labyvc;

public enum InputActivationMode {
    PUSH("Push"), DETECT("Detect"), ALWAYS("Always");
    public final String displayName;
    InputActivationMode(String displayName) { this.displayName = displayName; }
    public String getName() { return displayName; }
    @Override public String toString() { return displayName; }
}
