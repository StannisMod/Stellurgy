package dev.stannismod.stellurgy.environment;

/**
 * The control configurations a differential reading can be taken under (C33's DIFF-7). Each names
 * exactly what the apparatus changes — never a relabelling of the same state — so the difference
 * or sum of two readings under two configurations isolates one contribution exactly, which is
 * what the controls are for.
 */
public enum ControlConfiguration {

    /**
     * Everything as commanded: the environment as it is, the engineered source (if the reading
     * has one) at its commanded current, no nulling active.
     */
    NOMINAL,

    /**
     * The apparatus's ambient-field nulling is ACTIVE: the local magnetic field is bucked to zero
     * over the apparatus volume. At a natural site this removes the electromagnetic source
     * entirely, so the difference against a nominal reading is exactly the electromagnetic term
     * of the law; at an engineered source the coil's own field survives the null and the ambient
     * (and the ambient's cross term with the coil) does not. A conducting enclosure cannot do
     * this — only an active null can suppress static pickup.
     */
    FIELD_OFF,

    /**
     * The engineered source's current is REVERSED in sign. Its own field's square is unchanged by
     * the reversal while every term linear in the current — the ambient's cross term with the
     * coil — flips sign, so the sum of the nominal and reversed readings is twice the
     * even-in-current part with the cross term cancelled exactly. Meaningful only for a reading
     * with an engineered source: the natural placements have no current to reverse, and the law
     * refuses the configuration there rather than return a nominal reading under a control's
     * name.
     */
    REVERSED_CURRENT,

    /**
     * The engineered source draws its commanded electrical power through a dummy load instead of
     * the coil: no field is produced, the thermal and structural state the power buys is
     * unchanged. The apparatus's masses are the same, so the difference against a nominal reading
     * is exactly the coil's own contribution to the response — the field's square and the ambient
     * cross term — with heating and coil-position effects held common. Meaningful only for a
     * reading with an engineered source, and refused for the natural placements as above.
     */
    DUMMY_LOAD
}
