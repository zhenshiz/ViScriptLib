package com.viscript_lib.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 让 {@link com.viscript_lib.syncdata.ISkipDefaultedStream} 始终传输指定字段，例如依赖配置或随机生成的初始值。
 * 标在实际类型上时，整个对象沿用 LDLib2 的流式格式。标在父类上时，父类声明的字段始终传输。
 * 此注解不影响 NBT 持久化。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.TYPE})
public @interface DontSkipStream {
}
