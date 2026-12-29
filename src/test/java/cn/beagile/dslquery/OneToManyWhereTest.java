package cn.beagile.dslquery;

import cn.beagile.dslquery.annotation.DslColumn;
import cn.beagile.dslquery.annotation.DslJoinColumn;
import cn.beagile.dslquery.annotation.DslOneToMany;
import org.junit.jupiter.api.Test;

import javax.persistence.Column;
import javax.persistence.JoinColumn;
import javax.persistence.OneToMany;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

public class OneToManyWhereTest {
    @View("a")
    public static class A {
        @Column(name = "id")
        private String id;
        @Column(name = "status")
        private String status;
        @OneToMany(targetEntity = B.class)
        @JoinColumn(name = "id", referencedColumnName = "aId")
        private List<B> bs;
        @OneToMany(targetEntity = C.class)
        @JoinColumn(name = "id", referencedColumnName = "aId")
        private List<C> cs;
    }

    @View("b")
    public static class B {
        @Column(name = "id")
        private String id;
        @Column(name = "a_id")
        private String aId;
        @Column(name = "name")
        private String name;
        @Column(name = "age")
        private Integer age;
    }

    @View("c")
    public static class C {
        @Column(name = "id")
        private String id;
        @Column(name = "a_id")
        private String aId;
        @Column(name = "title")
        private String title;
    }

    @View("a")
    public static class QueryOnlyA {
        @DslColumn(name = "id")
        private String id;
        @DslColumn(name = "status")
        private String status;
        @DslOneToMany(queryOnly = true)
        @DslJoinColumn(name = "id", referencedColumnName = "aId")
        private List<B> bs;
    }

    private static <T> SQLQuery build(DSLQuery<T> query) {
        return new DSLSQLBuilder<>(query).build("");
    }

    @Test
    public void same_relation_conditions_in_one_and_group_share_one_exists() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.name eq x)(bs.age gt 3))");

        SQLQuery sql = build(query);

        assertEquals("select a.id id_,a.status status_ from a"
                        + " where (exists (select 1 from b bs_ex0 where bs_ex0.a_id = a.id"
                        + " and ((bs_ex0.name = :bs_ex0_p0) and (bs_ex0.age > :bs_ex0_p1))))",
                sql.getSql().replace("\n", ""));
        assertEquals("x", sql.getParams().get("bs_ex0_p0"));
        assertEquals(3, sql.getParams().get("bs_ex0_p1"));
        assertFalse(sql.getSql().toLowerCase().contains(" join "));
    }

    @Test
    public void root_and_relation_conditions_are_combined() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(status eq ACTIVE)(bs.name eq x))");

        SQLQuery sql = build(query);

        assertEquals("select a.id id_,a.status status_ from a"
                        + " where ((a.status = :p0) and exists (select 1 from b bs_ex0"
                        + " where bs_ex0.a_id = a.id and ((bs_ex0.name = :bs_ex0_p1))))",
                sql.getSql().replace("\n", ""));
        assertEquals("ACTIVE", sql.getParams().get("p0"));
        assertEquals("x", sql.getParams().get("bs_ex0_p1"));
    }

    @Test
    public void or_with_root_condition_does_not_require_children() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(or(status eq ACTIVE)(bs.name eq x))");

        SQLQuery sql = build(query);

        assertEquals("select a.id id_,a.status status_ from a"
                        + " where (((a.status = :p0)) or (exists (select 1 from b bs_ex1"
                        + " where bs_ex1.a_id = a.id and ((bs_ex1.name = :bs_ex1_p1)))))",
                sql.getSql().replace("\n", ""));
    }

    @Test
    public void same_relation_conditions_in_separate_where_calls_share_one_exists() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.name eq x))")
                .where("(and(bs.age gt 3))");

        SQLQuery sql = build(query);

        assertEquals(1, occurrences(sql.getSql(), "exists"));
        assertTrue(sql.getSql().contains("(bs_ex0.name = :bs_ex0_p0)"));
        assertTrue(sql.getSql().contains("(bs_ex0.age > :bs_ex0_p1)"));
    }

    @Test
    public void different_relations_get_different_exists() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.name eq x)(cs.title eq y))");

        SQLQuery sql = build(query);

        assertEquals(2, occurrences(sql.getSql(), "exists"));
        assertTrue(sql.getSql().contains("bs_ex0.a_id = a.id"));
        assertTrue(sql.getSql().contains("cs_ex0.a_id = a.id"));
        assertEquals("x", sql.getParams().get("bs_ex0_p0"));
        assertEquals("y", sql.getParams().get("cs_ex0_p1"));
    }

    @Test
    public void and_distributes_over_or_for_same_relation() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(or(status eq ACTIVE)(bs.name eq x))(bs.age gt 3))");

        SQLQuery sql = build(query);

        String normalized = sql.getSql().replaceAll("\\s+", " ");
        assertTrue(normalized.contains("((a.status = :p0) and exists (select 1 from b bs_ex0"));
        assertTrue(normalized.contains("(bs_ex0.age > :bs_ex0_p2)"));
        assertTrue(normalized.contains("exists (select 1 from b bs_ex1"));
        assertTrue(normalized.contains("(bs_ex1.name = :bs_ex1_p1)"));
        assertTrue(normalized.contains("(bs_ex1.age > :bs_ex1_p2)"));
        assertFalse(normalized.contains(" join "));
    }

    @Test
    public void count_sql_reuses_relation_where_without_join() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.name eq x)(bs.age gt 3))");

        SQLQuery sql = build(query);

        assertEquals("select count(*) from a"
                        + " where (exists (select 1 from b bs_ex0 where bs_ex0.a_id = a.id"
                        + " and ((bs_ex0.name = :bs_ex0_p0) and (bs_ex0.age > :bs_ex0_p1))))",
                sql.getCountSql().replace("\n", " "));
        assertFalse(sql.getCountSql().toLowerCase().contains(" join "));
    }

    @Test
    public void casts_and_prefixes_array_params() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.age in [1,2]))");

        SQLQuery sql = build(query);

        assertEquals(List.of(1, 2), sql.getParams().get("bs_ex0_p0"));
    }

    @Test
    public void unknown_target_field_fails() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .where("(and(bs.unknown eq x))");

        RuntimeException exception = assertThrows(RuntimeException.class, () -> build(query));

        assertEquals("field not found: unknown", exception.getMessage());
    }

    @Test
    public void query_only_relation_still_filters_but_does_not_load_children() {
        DSLQuery<QueryOnlyA> query = new DSLQuery<>(null, QueryOnlyA.class)
                .where("(and(bs.name eq x)(bs.age gt 3))");

        SQLQuery sql = build(query);
        assertTrue(sql.getSql().contains("exists (select 1 from b bs_ex0"));
        assertFalse(sql.getSql().toLowerCase().contains(" join "));

        QueryOnlyA master = new QueryOnlyA();
        master.id = "1";
        QueryExecutor queryExecutor = mock(QueryExecutor.class);
        new ColumnFields(query).fetchOneToManyFields(master, queryExecutor);

        verifyNoInteractions(queryExecutor);
        assertNull(master.bs);
    }

    @Test
    public void select_ignores_can_make_jpa_one_to_many_filter_only() {
        DSLQuery<A> query = new DSLQuery<>(null, A.class)
                .selectIgnores("bs", "cs")
                .where("(and(bs.name eq x)(bs.age gt 3))");

        SQLQuery sql = build(query);
        assertTrue(sql.getSql().contains("exists (select 1 from b bs_ex0"));
        assertFalse(sql.getSql().toLowerCase().contains(" join "));

        QueryExecutor queryExecutor = mock(QueryExecutor.class);
        new ColumnFields(query).fetchOneToManyFields(new A(), queryExecutor);

        verifyNoInteractions(queryExecutor);
    }

    private static int occurrences(String text, String keyword) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(keyword, index)) >= 0) {
            count++;
            index += keyword.length();
        }
        return count;
    }
}
