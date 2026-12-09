package dev.stannismod.stellurgy.gravity;

/** Field-frame state is owned by the actual body, independently on each side. */
public interface FieldFramedBody {
    WorldBodyFrameTick.State stellurgy$fieldFrame();
    void stellurgy$setFieldFrame(WorldBodyFrameTick.State state);
    WorldBodyFrameTick.Read stellurgy$worldFieldRead();
    void stellurgy$setWorldFieldRead(WorldBodyFrameTick.Read read);
    BodyFrameMove.Scope stellurgy$bodyMoveScope();
    void stellurgy$setBodyMoveScope(BodyFrameMove.Scope scope);
}
