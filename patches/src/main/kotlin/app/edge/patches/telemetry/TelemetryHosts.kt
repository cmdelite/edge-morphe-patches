package app.edge.patches.telemetry

import app.edge.patches.shared.deadHosts

/**
 * Telemetry, crash-reporting and attribution hosts found in Edge 159's dex files and in
 * `lib/arm64-v8a/libchrome.so`.
 *
 * Pattern adapted from weird-aftertaste/quetta-privacy-patches `Hosts.kt` (GPL-3.0-only):
 * every host is replaced by an equal-length RFC 2606 `.invalid` placeholder so the same
 * table can be used for dex string constants and for native shared libraries.
 */
internal val TELEMETRY_HOSTS = deadHosts(
    // Microsoft OneCollector / OneDS telemetry. The bare `events.data.microsoft.com`
    // entry catches regional and pipeline subdomains such as eu-mobile..., pf... and
    // self... that are present in libchrome.so.
    "mobile.events.data.microsoft.com",
    "self.events.data.microsoft.com",
    "events.data.microsoft.com",
    // Vortex experimentation / telemetry.
    "vortex.data.microsoft.com",
    // AppCenter / Application Insights crash and analytics upload.
    "in.appcenter.ms",
    "dc.services.visualstudio.com",
    // Microsoft Edge / MSN telemetry beacon.
    "browser.events.data.msn.com",
    // Adjust attribution SDK endpoints used by com.microsoft.edge.adjust, plus the bare
    // domains used by the SDK's link resolution suffix checks.
    "adjust.com",
    "adjust.io",
    "subscription.adjust.com",
    "subscription.adjust.io",
    "app.adjust.com",
    "app.adjust.io",
    "gdpr.adjust.com",
    "gdpr.adjust.io",
    "ssrv.adjust.com",
    "ssrv.adjust.io",
    // Chromium crash reporting endpoint observed in libchrome.so.
    "chromereporting-pa.googleapis.com",
)
