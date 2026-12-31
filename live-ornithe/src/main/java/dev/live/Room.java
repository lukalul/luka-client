package dev.live;

/** Implemented by classes that may get fields later: a class that is loaded cannot be given any, so they are kept in this array. */
public interface Room {
    Object[] live$f();

    void live$f(Object[] now);
}
