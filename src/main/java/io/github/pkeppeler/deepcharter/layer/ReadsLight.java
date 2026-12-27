package io.github.pkeppeler.deepcharter.layer;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * What this method does or answers depends on block or sky light, so a server GameTest that calls it must wait for
 * light under {@code FarChunks.Deadline}. The reads-light gate (gradle/gametest.gradle.kts) says where it goes.
 */
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.METHOD)
public @interface ReadsLight {}
