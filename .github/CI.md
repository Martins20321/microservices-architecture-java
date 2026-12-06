# CI do backend Java

O workflow valida PRs para `main` e pushes em `main` ou `ci/**`. Usa Java 17, o Maven Wrapper dos serviços e Maven para o CDK. PostgreSQL, MongoDB, RabbitMQ e Redis sobem apenas no runner, com imagens fixadas por digest, portas de loopback e credenciais fictícias. As chaves JWT são geradas a cada execução.

- Maven compila os módulos e executa os testes existentes. Os serviços são verificados em sequência e uma falha deixa a etapa vermelha mesmo se os módulos seguintes passarem.
- O teste de integração inicia os JARs e usa o Gateway e o Eureka reais. A instância de teste do Eureka atualiza seu cache de respostas mais frequentemente para reduzir a espera de inicialização. O fluxo exercita login, reserva, aprovação, recusa e estoque insuficiente com dados fictícios. Notificações, e-mail e desempenho ficam fora do cenário.
- Docker Compose tem sua configuração validada sem iniciar a pilha. Os Dockerfiles originais de Pedidos e Pagamentos são construídos com os JARs gerados pelo Maven. As imagens ficam no runner.
- CycloneDX gera um SBOM por módulo com dependências Maven resolvidas, incluindo dependências de teste. OSV consulta a base pública de avisos usando identificadores e versões de pacotes. Vulnerabilidades reportadas e falhas da ferramenta retornam erro. A verificação não abrange as camadas das imagens, serviços auxiliares ou código fonte Java.
- O artefato `ci-reports` reúne XMLs Maven, relatório de integração, logs dos serviços de teste e resultados SCA disponíveis, inclusive quando etapas anteriores falham. Uma falha antes da produção de um relatório deixa esse relatório indisponível.

Os Dockerfiles e o Compose original mantêm suas referências de imagem. Os digests dos serviços auxiliares devem ser atualizados em PRs revisados, com nova execução do CI. A entrega de alertas, k6 e o deploy AWS ficam fora do workflow.

## Análise estática de segurança

CodeQL é viável em repositórios públicos e cobre Java. A abertura de um segundo workflow com análise de múltiplos módulos e publicação de resultados demanda validação do proprietário, em especial da política de forks. Nesta etapa mantemos um único workflow e as permissões de leitura. CycloneDX, OSV e os testes atuais oferecem cobertura de dependências e comportamento. A análise estática de segurança permanece pendente.
