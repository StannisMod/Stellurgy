package dev.stannismod.stellurgy.test.contract;

import java.lang.annotation.*;

/**
 * A red-witness record: testimony that this test was seen RED on a broken production decision, on the
 * method whose verdict reddened. A witness is judged by reading it against the code and the test; no
 * build task, test task, merge or review replays it, and its drift is never a build failure.
 *
 * <p><b>Human witness form (the normal form).</b> {@link #member()} names the production decision broken
 * ({@code Class#member} or a resource path and key, {@code path#key}); {@link #note()} tells in plain words
 * what change was made to it (for instance "inverted the reach comparison in reaches"); {@link #fails()}
 * is the failure text the method gave; {@link #on()} is the day it was seen ({@code yyyy-mm-dd}), with
 * {@link #verdict()} naming the verdict when the method has several. A red observed once at authoring or
 * a real red already observed while developing or reproducing a bug is enough; nobody re-runs it later.</p>
 *
 * <p><b>Optional machine fragments.</b> A record may also carry {@link #at()} and {@link #replacedBy()}
 * ({@code ""} drops the fragment) when its author wants to leave a concrete substitution for the manual
 * diagnostic tool {@code WitnessReplay} to run on explicit request. They are never required when
 * {@code note} is given, {@code at} is never required to occur once for the build's check, and a record
 * carrying only {@code note} is skipped by {@code WitnessReplay} rather than failed. Either {@code note}
 * or {@code replacedBy} must be present; a supplied {@code replacedBy} never uses a constant
 * {@code true}/{@code false} condition (write {@code Boolean.TRUE} / {@code Boolean.FALSE}), because javac
 * drops code a constant rules out.</p>
 *
 * <p>The member is a decision of production, never a probe or a test instrument: the build fails on a
 * member whose declaring type is test or harness code. Several replacements kept in the older
 * {@link #together()} form are still accepted; see {@link #together()}. A prose record is
 * {@link LegacyWitness}, equally counted; an attempt that left the verdict green is {@link NotYetRed}.</p>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@Repeatable(RedWitness.List.class)
public @interface RedWitness {

    /** {@link #replacedBy()}'s default: distinguishes "not given" from {@code ""}, a dropped fragment. */
    String NOT_GIVEN = "\0not given";

    /** Which of the method's verdicts this break reddened, when it has more than one; else empty. */
    String verdict() default "";

    /**
     * The production decision broken: {@code Class#member} (an overloaded method with its parameter
     * types, a constructor as {@code Class#Class}, a field or enum constant by its name) or a resource and
     * key ({@code assets/stellurgy/lang/en_us.lang#msg.key}). Its declaring type must be production code.
     */
    String member() default "";

    /** Human description of the production change that reddened the verdict; either this or replacedBy. */
    String note() default "";

    /**
     * Optional machine fragment for the manual diagnostic replayer: copied from the member's body so a
     * manual run can replace it. Never required for the human form and never checked for occurrence by
     * the build; {@code ""} leaves the record human-only.
     */
    String at() default "";

    /**
     * Optional machine replacement for {@code at}: what the fragment becomes ({@code ""} drops it), used
     * only by a manually invoked replayer. Never required when {@code note} is given. Never a constant
     * {@code true}/{@code false} condition — use {@code Boolean.TRUE} / {@code Boolean.FALSE}.
     */
    String replacedBy() default NOT_GIVEN;

    /**
     * Historical multi-site form kept for existing records: two or more sites, each a member, a fragment
     * and its replacement, with {@link #member()}, {@link #at()} and {@link #replacedBy()} unset. Never
     * required for new human witnesses, which describe a multi-guard break in {@link #note()} instead.
     */
    Site[] together() default {};

    /** The failure message text the method gave when seen red. */
    String fails() default "";

    /** The day the witness was seen, {@code yyyy-mm-dd}. */
    String on() default "";

    /**
     * One replacement of a historical {@link #together()} record: the member, the fragment and what it
     * becomes. Kept so existing records and the manual diagnostic tool continue to work.
     */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({})
    @interface Site {
        String member();

        String at();

        String replacedBy();
    }

    /** The container javac builds when a method carries more than one record. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.METHOD, ElementType.TYPE})
    @interface List {
        RedWitness[] value();
    }
}
