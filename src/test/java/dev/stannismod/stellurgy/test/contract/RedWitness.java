package dev.stannismod.stellurgy.test.contract;

import java.lang.annotation.*;

/**
 * This test was seen RED with production broken, and here is what was broken: the record a reviewer
 * re-runs, on the method whose verdict it reddened.
 *
 * <p>One form, the replayable one: {@link #member()}, {@link #at()}, {@link #replacedBy()},
 * {@link #fails()}, {@link #on()} (and {@link #verdict()} when the method has several). The fragment
 * {@code at} occurs once in the member's body, becomes {@code replacedBy} ({@code ""} drops it), and the
 * method then fails with a message starting {@code fails}. A tool applies it, runs the method and
 * restores the file, so anyone can re-run it. The member is a decision of production -- or of the test
 * system's own judges, a list the build names -- never a probe or a harness instrument: the build fails
 * on any other.</p>
 *
 * <p><b>Several replacements at once</b> ({@link #together()}): a contract held by two independent
 * defences, each enough alone, has no single break that reddens it. Such a record names its sites in
 * {@code together} -- two or more, each a member, a fragment and its replacement under the rules above --
 * and leaves {@link #member()}, {@link #at()} and {@link #replacedBy()} unset. The replay holds it to two
 * conditions: applied TOGETHER the sites redden the verdict (the failure contains {@code fails}), and
 * applied ALONE each leaves the method GREEN. A site that reddens alone refuses the record -- one
 * replacement is enough, and it is a single record -- so the form can never be the easy way to write a
 * witness.</p>
 *
 * <p>A record taken before this form existed is a {@link LegacyWitness}; an attempt that left the
 * verdict green is not a witness at all, see {@link NotYetRed}.</p>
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
     * The production member broken: {@code Class#member} -- a method by its name, an overloaded one with its
     * parameter types ({@code Class#member(Type,Type)}), a constructor as {@code Class#Class}, a field or an
     * enum constant by its name; a nested type's member through {@code Outer.Inner}, an enum constant body's
     * through {@code Enum.CONSTANT#m}; a type whose file name several files bear led by its package,
     * {@code dev.x.ClientProxy#m} -- or a resource and key, {@code assets/stellurgy/lang/en_US.lang#msg.key}.
     * The whole rule is {@code MemberAddress}'s; a record naming no single member is refused, never picked.
     */
    String member() default "";

    /** A fragment of the member's body, copied exactly, occurring once in it; whitespace is free. */
    String at() default "";

    /**
     * What the fragment was replaced by; {@code ""} drops it. A condition is written {@code Boolean.TRUE} /
     * {@code Boolean.FALSE}, never the constant: javac drops the code a constant rules out.
     */
    String replacedBy() default NOT_GIVEN;

    /**
     * The sites of a record whose verdict only reddens with several replacements applied at once -- two or
     * more, none of which reddens it alone. Empty for the single-site form.
     */
    Site[] together() default {};

    /** The start of the failure message the verdict gave. */
    String fails() default "";

    /** The day the witness was taken, {@code yyyy-mm-dd}. */
    String on() default "";

    /**
     * One replacement of a {@link #together()} record: the member, the fragment occurring once in it, and
     * what it becomes -- each under the rules of the single-site form's parts of the same name.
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
