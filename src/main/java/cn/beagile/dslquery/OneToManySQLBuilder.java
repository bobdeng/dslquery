package cn.beagile.dslquery;

import com.google.gson.Gson;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 一对多 exists 子查询内的字段与参数构建器。
 * 字段名相对于子对象，SQL 中统一加上子查询表别名。
 */
class OneToManySQLBuilder implements SQLBuilder {
    private final String relationName;
    private final String alias;
    private final ColumnFields targetFields;
    private final Map<String, Object> params;
    private final String paramPrefix;
    private final int timezoneOffset;

    OneToManySQLBuilder(String relationName, String alias, ColumnFields targetFields,
                        Map<String, Object> params, String paramPrefix, int timezoneOffset) {
        this.relationName = relationName;
        this.alias = alias;
        this.targetFields = targetFields;
        this.params = params;
        this.paramPrefix = paramPrefix;
        this.timezoneOffset = timezoneOffset;
    }

    @Override
    public void addParamArray(String paramName, String fieldName, String value) {
        ColumnField field = findField(fieldName);
        params.put(paramName, Arrays.stream(new Gson().fromJson(value, String[].class))
                .map(it -> DSLSQLBuilder.castValueByField(it, field.getField(), timezoneOffset))
                .collect(Collectors.toList()));
    }

    @Override
    public void addParam(String paramName, String fieldName, String value) {
        ColumnField field = findField(fieldName);
        params.put(paramName, DSLSQLBuilder.castValueByField(value, field.getField(), timezoneOffset));
    }

    @Override
    public String aliasOf(String field) {
        return alias + "." + findField(field).columnName();
    }

    @Override
    public String paramName(String rawParamName) {
        return paramPrefix + rawParamName;
    }

    private ColumnField findField(String fieldName) {
        String relativeName = fieldName.startsWith(relationName + ".")
                ? fieldName.substring(relationName.length() + 1)
                : fieldName;
        ColumnField field = targetFields.findFieldByName(relativeName);
        if (field.isJoined()) {
            throw new RuntimeException("one-to-many filter only supports fields of target object: " + fieldName);
        }
        return field;
    }
}
