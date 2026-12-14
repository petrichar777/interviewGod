import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 极简 SQL 执行器：用于在无 mysql 客户端的环境下跑幂等迁移脚本。
 *
 * <pre>
 * DB_URL=... DB_USER=... DB_PASSWORD=... java -cp mysql-connector-j.jar SqlRunner.java path/to.sql
 * </pre>
 *
 * 凭据只从环境变量读取，不写死在文件里。按分号切分语句（脚本内不含字符串字面量中的分号），
 * SELECT 会打印结果集，便于迁移后自检。
 */
public class SqlRunner {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("用法：java SqlRunner.java <sql-file>");
            System.exit(1);
        }
        String url = env("DB_URL",
                "jdbc:mysql://106.53.9.56:3306/interviewmaster?useUnicode=true&characterEncoding=UTF-8"
                        + "&useSSL=true&serverTimezone=Asia/Shanghai&allowMultiQueries=true");
        String user = env("DB_USER", "InterviewMaster");
        String password = env("DB_PASSWORD", null);
        if (password == null) {
            System.err.println("缺少环境变量 DB_PASSWORD");
            System.exit(1);
        }

        String sql = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
        List<String> statements = split(sql);
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement stmt = conn.createStatement()) {
            for (String statement : statements) {
                String executable = stripComments(statement);
                if (executable.isBlank()) {
                    continue;
                }
                String head = executable.lines().findFirst().orElse("").trim();
                boolean isQuery = executable.trim().toUpperCase().startsWith("SELECT");
                if (isQuery) {
                    try (ResultSet rs = stmt.executeQuery(executable)) {
                        printResultSet(rs);
                    }
                } else {
                    stmt.execute(executable);
                    System.out.println("OK  " + head);
                }
            }
        }
        System.out.println("DONE " + statements.size() + " 条语句");
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static List<String> split(String sql) {
        List<String> list = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                list.add(current.toString().trim());
                current.setLength(0);
            }
        }
        if (!current.toString().isBlank()) {
            list.add(current.toString().trim());
        }
        return list;
    }

    private static String stripComments(String statement) {
        StringBuilder sb = new StringBuilder();
        for (String line : statement.split("\n")) {
            if (line.trim().startsWith("--")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString().trim().replaceAll(";\\s*$", "");
    }

    private static void printResultSet(ResultSet rs) throws Exception {
        ResultSetMetaData meta = rs.getMetaData();
        int cols = meta.getColumnCount();
        StringBuilder header = new StringBuilder();
        for (int i = 1; i <= cols; i++) {
            header.append(meta.getColumnLabel(i)).append(i < cols ? " | " : "");
        }
        System.out.println(header);
        int rows = 0;
        while (rs.next()) {
            StringBuilder row = new StringBuilder();
            for (int i = 1; i <= cols; i++) {
                row.append(rs.getString(i)).append(i < cols ? " | " : "");
            }
            System.out.println("    " + row);
            rows++;
        }
        System.out.println("    (" + rows + " 行)");
    }
}
