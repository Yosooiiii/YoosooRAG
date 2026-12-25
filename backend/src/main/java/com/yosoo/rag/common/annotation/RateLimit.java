package com.yosoo.rag.common.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    String key() default "";

    int permitsPerMinute() default 30;

    Scope scope() default Scope.USER;

    enum Scope {
        USER, IP, GLOBAL
    }
}
