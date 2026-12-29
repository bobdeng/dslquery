package cn.beagile.dslquery.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * DSL Query one-to-many annotation.
 * Alternative to javax.persistence.OneToMany / jakarta.persistence.OneToMany
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DslOneToMany {
    /**
     * The field that owns the relationship
     */
    String mappedBy() default "";

    /**
     * 仅用于 where 条件过滤，不自动加载子对象列表。
     * 开启后该关系仍可用于 where 中如 bs.name 的条件，但查询结果后不会补查子列表。
     */
    boolean queryOnly() default false;
}
