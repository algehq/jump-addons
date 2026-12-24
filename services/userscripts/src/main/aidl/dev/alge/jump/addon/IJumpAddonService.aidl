package dev.alge.jump.addon;

interface IJumpAddonService {
    String getManifest();
    void start();
    void stop();
    String getState();
    String createUiToken();
    String getPageScripts(String url);
}
