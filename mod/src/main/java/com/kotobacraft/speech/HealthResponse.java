package com.kotobacraft.speech;

import java.util.ArrayList;
import java.util.List;

/** GET /health response (CONTRACTS.md §2.1). */
public final class HealthResponse {
    public boolean ok;
    public String version = "";
    public String asrBackend = "";
    public String pitchBackend = "";
    public boolean modelsReady;
    public List<String> languages = new ArrayList<>();
}
