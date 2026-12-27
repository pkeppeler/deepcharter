package io.github.pkeppeler.deepcharter.layer;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * What this method does or answers depends on block or sky light, so a server GameTest that calls it reads light (the
 * light-wait gate) and must wait for light under {@code FarChunks.Deadline}. The reads-light gate
 * (gradle/gametest.gradle.kts) puts it on every method that reads light or calls a method that carries it, up to the
 * call that says why the dependency stops there.
 */
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.METHOD)
public @interface ReadsLight {}
