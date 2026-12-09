package visao;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;

import javax.swing.SwingUtilities;

// Desativa a tentativa do Spring de auto-conectar ao Banco de Dados na subida
@SpringBootApplication(exclude = {
        DataSourceAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class
})
public class Main {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            SistemaVendasSAP tela = new SistemaVendasSAP();
            tela.setVisible(true);

            // Foca no campo de pesquisa imediatamente após abrir a janela
            SwingUtilities.invokeLater(tela::focarPesquisaProduto);
        });
    }
}