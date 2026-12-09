package util;

public class SmartProductMatcher {

    public static double calcularSimilaridade(String s1, String s2) {
        if (s1 == null || s2 == null) return 0.0;

        String str1 = s1.toLowerCase().trim();
        String str2 = s2.toLowerCase().trim();

        int distance = calcularDistanciaLevenshtein(str1, str2);
        int maxLength = Math.max(str1.length(), str2.length());

        if (maxLength == 0) return 100.0;
        return (1.0 - ((double) distance / maxLength)) * 100.0;
    }

    private static int calcularDistanciaLevenshtein(String lhs, String rhs) {
        int len0 = lhs.length() + 1;
        int len1 = rhs.length() + 1;

        int[] cost = new int[len0];
        int[] newcost = new int[len0];

        for (int i = 0; i < len0; i++) cost[i] = i;

        for (int j = 1; j < len1; j++) {
            newcost[0] = j;
            for (int i = 1; i < len0; i++) {
                int match = (lhs.charAt(i - 1) == rhs.charAt(j - 1)) ? 0 : 1;
                int cost_replace = cost[i - 1] + match;
                int cost_insert = cost[i] + 1;
                int cost_delete = newcost[i - 1] + 1;
                newcost[i] = Math.min(Math.min(cost_insert, cost_delete), cost_replace);
            }
            int[] swap = cost;
            cost = newcost;
            newcost = swap;
        }
        return cost[len0 - 1];
    }
}