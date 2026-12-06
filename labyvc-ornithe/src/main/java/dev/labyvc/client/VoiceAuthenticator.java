package dev.labyvc.client;

@FunctionalInterface
public interface VoiceAuthenticator {
    AuthenticationResponse request(String serverHash) throws Exception;
}
