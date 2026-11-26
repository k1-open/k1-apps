package utils;
import java.util.List;
import java.util.function.Function;

    public class ListUtils {
        /**
         * 把 List<T> 提取指定字段，转换成 String[]
         * @param list 源集合
         * @param mapper 提取方法引用
         * @return String数组
         */
        public static <T> String[] listToStringArray(List<T> list, Function<T, String> mapper) {
            if (list == null || list.isEmpty()) {
                return new String[0];
            }
            return list.stream()
                    .map(mapper)
                    .toArray(String[]::new);
        }
    }


