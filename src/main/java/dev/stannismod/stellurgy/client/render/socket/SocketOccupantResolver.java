package dev.stannismod.stellurgy.client.render.socket;

import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;

/**
 * Single production handoff from an already-read placeholder occupant state to the part visual
 * resolver, shared by the client render context and joint tests so a broken handoff is witnessed
 * between the placeholder read and resolution rather than inside either side alone.
 */
public final class SocketOccupantResolver {

    private SocketOccupantResolver() {
    }

    public static SocketPartOutcome resolve(String machineId, SocketSpec socket, boolean isPlaceholder,
                                            boolean masterMatches, IBlockState replacedState,
                                            PartVisualResolver resolver) {
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        if (resolver == null) {
            throw new IllegalArgumentException("resolver: must be non-null");
        }
        if (!isPlaceholder || !masterMatches) {
            return SocketPartOutcome.failed(machineId, socket.getId(), null,
                    SocketPartOutcome.REASON_EMPTY_OCCUPANT);
        }
        if (replacedState == null || replacedState.getBlock() == Blocks.AIR) {
            return SocketPartOutcome.failed(machineId, socket.getId(), null,
                    SocketPartOutcome.REASON_EMPTY_OCCUPANT);
        }
        return resolver.resolve(machineId, socket, PartVisualKeys.fromBlockState(replacedState));
    }
}
