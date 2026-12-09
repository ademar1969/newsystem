package estoque;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.10.0: ordem das paradas pelas coordenadas. Sai da origem (empresa), vai sempre ao ponto mais proximo
 * (vizinho mais proximo) e depois melhora a ordem trocando trechos que se cruzam (2-opt).
 * Distancias em linha reta (Haversine) - a distancia real pela rua e maior.
 */
public final class RotaRetirada {

    private RotaRetirada() { }

    /** Um ponto da rota. */
    public static class Ponto<T> {
        public final double lat, lon;
        public final T dado;

        public Ponto(double lat, double lon, T dado) {
            this.lat = lat;
            this.lon = lon;
            this.dado = dado;
        }
    }

    /** km em linha reta. */
    public static double km(double la1, double lo1, double la2, double lo2) {
        double r = 6371.0, dLa = Math.toRadians(la2 - la1), dLo = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dLa / 2) * Math.sin(dLa / 2)
                + Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /**
     * Ordena as paradas. origem pode ser null (comeca pelo ponto mais ao norte-oeste... na pratica o primeiro).
     * voltar = a rota termina na origem (conta o trecho de volta na melhoria).
     */
    public static <T> List<Ponto<T>> ordenar(Ponto<?> origem, List<Ponto<T>> paradas, boolean voltar) {
        List<Ponto<T>> resto = new ArrayList<>(paradas);
        List<Ponto<T>> rota = new ArrayList<>();
        if (resto.isEmpty()) return rota;
        double la = origem != null ? origem.lat : resto.get(0).lat, lo = origem != null ? origem.lon : resto.get(0).lon;
        while (!resto.isEmpty()) {
            int melhor = 0;
            double dm = Double.MAX_VALUE;
            for (int i = 0; i < resto.size(); i++) {
                double d = km(la, lo, resto.get(i).lat, resto.get(i).lon);
                if (d < dm) { dm = d; melhor = i; }
            }
            Ponto<T> p = resto.remove(melhor);
            rota.add(p);
            la = p.lat;
            lo = p.lon;
        }
        // 2-opt: inverte trechos enquanto encurtar
        boolean melhorou = true;
        int voltas = 0;
        while (melhorou && voltas++ < 200) {
            melhorou = false;
            for (int i = 0; i < rota.size() - 1; i++) {
                for (int k = i + 1; k < rota.size(); k++) {
                    double antes = trecho(origem, rota, i - 1, i) + trecho(origem, rota, k, k + 1, voltar);
                    double depois = trecho(origem, rota, i - 1, k) + trecho(origem, rota, i, k + 1, voltar);
                    if (depois + 1e-9 < antes) {
                        java.util.Collections.reverse(rota.subList(i, k + 1));
                        melhorou = true;
                    }
                }
            }
        }
        return rota;
    }

    /** Distancia entre a posicao a e b da rota (-1 = origem). */
    private static double trecho(Ponto<?> origem, List<? extends Ponto<?>> rota, int a, int b) {
        return trecho(origem, rota, a, b, true);
    }

    private static double trecho(Ponto<?> origem, List<? extends Ponto<?>> rota, int a, int b, boolean voltar) {
        Ponto<?> pa = a < 0 ? origem : rota.get(a);
        Ponto<?> pb;
        if (b >= rota.size()) {
            if (!voltar || origem == null) return 0; // fim da rota sem volta
            pb = origem;
        } else pb = rota.get(b);
        if (pa == null || pb == null) return 0;
        return km(pa.lat, pa.lon, pb.lat, pb.lon);
    }

    /** Total da rota (com a volta, se pedir). */
    public static double total(Ponto<?> origem, List<? extends Ponto<?>> rota, boolean voltar) {
        double t = 0;
        Ponto<?> ant = origem;
        for (Ponto<?> p : rota) {
            if (ant != null) t += km(ant.lat, ant.lon, p.lat, p.lon);
            ant = p;
        }
        if (voltar && origem != null && ant != null) t += km(ant.lat, ant.lon, origem.lat, origem.lon);
        return t;
    }
}
