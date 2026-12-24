package dev.stannismod.stellurgy.test.contract;

import java.lang.annotation.*;

/**
 * A red-witness record written as free prose: this test was seen red with production broken, told in a
 * sentence naming what was broken and the failure it gave. It counts as the method's witness exactly like
 * {@link RedWitness} -- a clause its method pins stays pinned -- with no list membership requirement and
 * no obligation to convert it into another form when the test is edited. It is never replayed by a gate.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@Repeatable(LegacyWitness.List.class)
public @interface LegacyWitness {

    /** The record, in prose. */
    String prose();

    /** The container javac builds when a method carries more than one record. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.METHOD, ElementType.TYPE})
    @interface List {
        LegacyWitness[] value();
    }
}
