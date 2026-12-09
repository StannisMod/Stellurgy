package dev.stannismod.stellurgy.test.trace;

/** Attaches only the test recorder of an active native feature pass to its transient primer. */
public interface PrimerMaterialTraceAccess {
    void stellurgyTest$setMaterialTrace(FeatureMaterialTrace trace);
}
