package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One derived socket of a successfully generated composition. Either a parametric RUN socket (outcome
 * null; geometry is in GeneratedComposition's run mesh for its frame group) or a resolved CELL detail
 * socket (outcome non-null and successful; placed by socket's local basis). sourceCells is non-empty
 * provenance naming the real member cells this socket accounts for.
 */
public final class GeneratedSocket {

    private final SocketSpec socket;
    private final String role;
    private final List<CompositionMemberCell> sourceCells;
    private final SocketPartOutcome outcome;

    private GeneratedSocket(SocketSpec socket, String role,
                            List<CompositionMemberCell> sourceCells, SocketPartOutcome outcome) {
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        if (role == null || role.trim().isEmpty()) {
            throw new IllegalArgumentException("role: must be non-blank");
        }
        if (sourceCells == null || sourceCells.isEmpty()) {
            throw new IllegalArgumentException("sourceCells: provenance must be non-empty");
        }
        List<CompositionMemberCell> copy = new ArrayList<CompositionMemberCell>(sourceCells.size());
        for (CompositionMemberCell c : sourceCells) {
            if (c == null) {
                throw new IllegalArgumentException("sourceCells: elements must be non-null");
            }
            copy.add(c);
        }
        this.socket = socket;
        this.role = role;
        this.sourceCells = Collections.unmodifiableList(copy);
        this.outcome = outcome;
    }

    public static GeneratedSocket forRun(SocketSpec socket, String role,
                                         List<CompositionMemberCell> sourceCells) {
        if (socket == null || socket.getSizeClass() != SizeClass.RUN) {
            throw new IllegalArgumentException("run socket must have sizeClass RUN");
        }
        return new GeneratedSocket(socket, role, sourceCells, null);
    }

    public static GeneratedSocket forDetail(SocketSpec socket, String role,
                                            CompositionMemberCell sourceCell,
                                            SocketPartOutcome outcome) {
        if (socket == null || socket.getSizeClass() != SizeClass.CELL) {
            throw new IllegalArgumentException("detail socket must have sizeClass CELL");
        }
        if (outcome == null || !outcome.isSuccess()) {
            throw new IllegalArgumentException("detail outcome must be resolved");
        }
        return new GeneratedSocket(socket, role,
                Collections.singletonList(sourceCell), outcome);
    }

    public SocketSpec getSocket() {
        return socket;
    }

    public String getRole() {
        return role;
    }

    public List<CompositionMemberCell> getSourceCells() {
        return sourceCells;
    }

    /** Null for parametric run sockets. */
    public SocketPartOutcome getOutcome() {
        return outcome;
    }

    public boolean isRun() {
        return outcome == null;
    }
}
