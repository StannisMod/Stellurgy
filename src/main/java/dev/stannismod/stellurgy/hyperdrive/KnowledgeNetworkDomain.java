package dev.stannismod.stellurgy.hyperdrive;

import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain;

/**
 * The site's knowledge network: which blocks a crafting site can reach the expedition's evidence
 * through. A navigation computer is the installed database — its crystal slots are where a site's
 * measurements are held — and a precision assembler is the consumer that asks; both are nodes of
 * this one domain, so a machine standing beside a database reads it by asking the component they
 * share, and a machine standing alone finds only its own operators' pockets.
 *
 * <p>Its own domain and not a member of any commodity network: knowledge is not energy, and the
 * evidence gate asks a question of reachability — "what does this site reach" — never one of flow
 * or capacity. The one thing the domain overrides is the primitive's component span: a component
 * of this domain is built over every registered node, because a node with no flow role is still a
 * database or a machine the site reaches — membership and block adjacency are the whole
 * mechanic.</p>
 */
public final class KnowledgeNetworkDomain extends SubsystemNetworkDomain {

    /**
     * Effectively final, process lifetime: built once at class initialisation. A domain holds
     * nothing but its name.
     */
    public static final KnowledgeNetworkDomain INSTANCE = new KnowledgeNetworkDomain();

    private KnowledgeNetworkDomain() {
        super("Knowledge");
    }

    /**
     * A knowledge component is the set of positions a site's network reaches: every registered
     * node joins by block adjacency, because a database or a machine with no flow role is still a
     * member of the site.
     */
    @Override
    public boolean componentsSpanRegisteredNodes() {
        return true;
    }
}
