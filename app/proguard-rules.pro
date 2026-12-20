# Keep rules for Thunderclap's release build (R8 minify + shrinkResources).
#
# None are needed today; R8 reports no warnings. Checked:
# - Media3 ExoPlayer/Transformer/Effect ship their own consumer rules (decoder/extractor reflection).
# - org.json is the Android framework copy at runtime (the Maven artifact is test-only).
# - MicSources loads com.fearmikey.thunderclap.audio.FileMicSource by reflection, but that class only
#   exists in the debug source set. Release builds skip the lookup (not debuggable) and would fall
#   back to the microphone anyway (runCatching), so it must NOT be kept or added here.
# Add a rule only together with the R8 warning or crash that needs it.
