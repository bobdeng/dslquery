package cn.beagile.dslquery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 把 where 中的一对多路径条件（如 bs.name）改写为相关 exists 子查询。
 *
 * 同一个 where 中，同一个 and 分支下、同一个一对多关系的条件会合并进一个 exists，
 * 也就是要求同一条子记录满足这些条件；or 分支按布尔分配律独立生成 exists。
 */
class OneToManyWhereSQLBuilder {
    private final DSLSQLBuilder<?> rootBuilder;
    private final ColumnFields rootFields;
    private final List<ComplexExpression> whereList;
    private final Map<String, One2ManyField> relations = new HashMap<>();
    private final Map<Class<?>, ColumnFields> targetFieldsCache = new HashMap<>();
    private final Map<String, Object> params;
    private final int timezoneOffset;

    OneToManyWhereSQLBuilder(DSLSQLBuilder<?> rootBuilder, ColumnFields rootFields, List<ComplexExpression> whereList) {
        this.rootBuilder = rootBuilder;
        this.rootFields = rootFields;
        this.whereList = whereList;
        this.params = rootBuilder.getParams();
        this.timezoneOffset = rootBuilder.getTimezoneOffset();
        rootFields.oneToManyFields().forEach(relation -> relations.put(relation.name(), relation));
    }

    boolean hasRelationConditions() {
        return whereList.stream().anyMatch(this::containsRelation);
    }

    String build() {
        List<FilterExpression> all = new ArrayList<>(whereList);
        ComplexExpression expression = new ComplexExpression("and", all);
        List<List<FilterExpression>> terms = dnf(expression);
        List<String> termSqls = new ArrayList<>();
        for (int i = 0; i < terms.size(); i++) {
            termSqls.add(toTermSQL(terms.get(i), i));
        }
        if (termSqls.size() == 1) {
            return termSqls.get(0);
        }
        return "(" + String.join(" or ", termSqls) + ")";
    }

    /**
     * 转换为析取范式，保证同一个 and 分支中的同关系条件落到同一个 exists。
     * 不含一对多条件的子树保持原样，不再展开。
     */
    private List<List<FilterExpression>> dnf(FilterExpression expression) {
        if (!containsRelation(expression)) {
            return Collections.singletonList(Collections.singletonList(expression));
        }
        if (expression instanceof SingleExpression) {
            return Collections.singletonList(Collections.singletonList(expression));
        }
        ComplexExpression complex = (ComplexExpression) expression;
        if ("and".equals(complex.getCondition())) {
            List<List<FilterExpression>> result = new ArrayList<>();
            result.add(new ArrayList<>());
            for (FilterExpression child : complex.getExpressions()) {
                result = andTerms(result, dnf(child));
            }
            return result;
        }
        List<List<FilterExpression>> result = new ArrayList<>();
        for (FilterExpression child : complex.getExpressions()) {
            result.addAll(dnf(child));
        }
        return result;
    }

    private List<List<FilterExpression>> andTerms(List<List<FilterExpression>> leftTerms,
                                                  List<List<FilterExpression>> rightTerms) {
        List<List<FilterExpression>> result = new ArrayList<>();
        for (List<FilterExpression> left : leftTerms) {
            for (List<FilterExpression> right : rightTerms) {
                List<FilterExpression> combined = new ArrayList<>(left);
                combined.addAll(right);
                result.add(combined);
            }
        }
        return result;
    }

    private boolean containsRelation(FilterExpression expression) {
        if (expression instanceof SingleExpression) {
            return relationOf((SingleExpression) expression) != null;
        }
        return ((ComplexExpression) expression).getExpressions().stream().anyMatch(this::containsRelation);
    }

    private One2ManyField relationOf(SingleExpression expression) {
        String field = expression.getField();
        int index = field.indexOf('.');
        if (index <= 0) {
            return null;
        }
        return relations.get(field.substring(0, index));
    }

    private String toTermSQL(List<FilterExpression> atoms, int termIndex) {
        List<String> parts = new ArrayList<>();
        Map<One2ManyField, List<SingleExpression>> relationAtoms = new LinkedHashMap<>();
        for (FilterExpression atom : atoms) {
            if (atom instanceof SingleExpression) {
                One2ManyField relation = relationOf((SingleExpression) atom);
                if (relation != null) {
                    relationAtoms.computeIfAbsent(relation, key -> new ArrayList<>())
                            .add((SingleExpression) atom);
                    continue;
                }
            }
            parts.add(atom.toSQL(rootBuilder));
        }
        for (Map.Entry<One2ManyField, List<SingleExpression>> entry : relationAtoms.entrySet()) {
            parts.add(existsSQL(entry.getKey(), entry.getValue(), termIndex));
        }
        return "(" + String.join(" and ", parts) + ")";
    }

    private String existsSQL(One2ManyField relation, List<SingleExpression> atoms, int termIndex) {
        String alias = relation.name() + "_ex" + termIndex;
        ColumnFields targetFields = targetFields(relation);
        ColumnField childField = targetFields.findFieldByName(relation.childFieldName());
        ColumnField masterField = rootFields.findFieldByName(relation.masterFieldName());
        String correlation = alias + "." + childField.columnName() + " = " + masterField.selectName();
        String paramPrefix = alias + "_";
        OneToManySQLBuilder scopedBuilder = new OneToManySQLBuilder(
                relation.name(), alias, targetFields, params, paramPrefix, timezoneOffset);
        String inner = atoms.stream()
                .map(atom -> atom.toSQL(scopedBuilder))
                .collect(Collectors.joining(" and ", "(", ")"));
        return "exists (select 1 from " + targetFields.from() + " " + alias
                + " where " + correlation + " and " + inner + ")";
    }

    private ColumnFields targetFields(One2ManyField relation) {
        return targetFieldsCache.computeIfAbsent(relation.targetClass(), targetClass -> {
            DSLQuery<?> targetQuery = new DSLQuery<>(null, targetClass);
            return new ColumnFields(targetQuery);
        });
    }
}
