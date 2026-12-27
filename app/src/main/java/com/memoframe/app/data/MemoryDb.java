package com.memoframe.app.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 管理本机 SQLite 的文件和版本。初次安装使用完整结构，已有数据库保留数据并按需升级。 */
public final class MemoryDb extends SQLiteOpenHelper {
    private static final int VERSION = 14;
    private final Context context;

    /** 把省略的参数补成默认值，再调用同类的完整构造方法。 */
    public MemoryDb(Context context) {
        this(context, "memory.db");
    }

    /** 从传入的页面取得应用上下文，供 MemoryDb 后续访问系统资源。 */
    public MemoryDb(Context context, String name) {
        super(context, name, null, VERSION);
        this.context = context.getApplicationContext();
    }

    /** 在创建或升级表之前启用数据库外键约束，保证关联关系由 SQLite 统一检查。 */
    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    /** 新安装直接使用当前表结构，所有表建好后再插入内置分类和游客资料。 */
    @Override public void onCreate(SQLiteDatabase db) {
        executeStatements(db, readSql("schema.sql"));
    }

    /** SQLiteOpenHelper 会把版本更新包在同一个事务里。只执行目标范围内的步骤，途中失败交给系统回滚。 */
    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from < 1 || from >= to || to > VERSION) {
            throw new IllegalStateException("Missing migration " + from + " → " + to);
        }
        String[] sections = readSql("migrations.sql").split("(?m)^-- version ");
        for (int version = from + 1; version <= to; version++) {
            if (version >= sections.length || !sections[version].startsWith(version + "\n")) {
                throw new IllegalStateException("Missing migration v" + version);
            }
            String section = sections[version];
            executeStatements(db, section.substring(section.indexOf('\n') + 1));
        }
    }

    /** 从主模块 assets/db 读取随包 SQL，保留换行以便识别版本边界与单行注释。 */
    private String readSql(String name) {
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                context.getAssets().open("db/" + name), StandardCharsets.UTF_8))) {
            StringBuilder sql = new StringBuilder();
            for (String line; (line = reader.readLine()) != null; ) sql.append(line).append('\n');
            return sql.toString();
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load db/" + name, error);
        }
    }

    /** 随包文件只使用以分号结尾的独立 SQL，跳过末尾空行，按书写顺序交给系统执行。 */
    private static void executeStatements(SQLiteDatabase db, String sql) {
        for (String statement : sql.split(";")) {
            if (!statement.isBlank()) db.execSQL(statement);
        }
    }
}
