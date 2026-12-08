# CI do backend Java

O workflow tem dois jobs independentes. Ambos rodam em PRs para `main` e em pushes em `main` ou `ci/**`. Usam Java 17, o Maven Wrapper dos serviços e Maven para o CDK. PostgreSQL, MongoDB, RabbitMQ, Redis e Mailpit sobem apenas na validação funcional, com imagens fixadas por digest, portas de loopback e credenciais fictícias. As chaves JWT são geradas a cada execução.

- Maven compila os módulos e executa os testes existentes. Os serviços são verificados em sequência e uma falha deixa a etapa vermelha mesmo se os módulos seguintes passarem.
- O teste de integração inicia os JARs e usa o Gateway e o Eureka reais. A instância de teste do Eureka atualiza seu cache de respostas mais frequentemente para reduzir a espera de inicialização. O fluxo usa dados fictícios para testar login, reserva, cálculo do total do pagamento com mais de uma unidade, aprovação, recusa e estoque insuficiente.
- Na aprovação, o teste espera o e-mail do serviço de Notificações na caixa SMTP local do Mailpit. Assim, verifica a entrega do evento pelo RabbitMQ e os dados do e-mail: destinatário, data do pedido, produto, quantidade, preço unitário e total. A caixa de teste usa endereços fictícios. O envio por um provedor real, o e-mail de recusa e o desempenho ficam fora do cenário.
- Docker Compose tem sua configuração validada sem iniciar a pilha. Os Dockerfiles originais de Pedidos e Pagamentos são construídos com os JARs gerados pelo Maven. As imagens ficam no runner.
- `ci-functional` reúne XMLs Maven, relatório JUnit e logs da integração. `ci-security` reúne os SBOMs, árvores Maven, relatório OSV integral, classificação em CSV e revisões comparadas. Ambos são publicados mesmo em falha, com os arquivos já gerados.

Os Dockerfiles e o Compose original mantêm suas referências de imagem. Os digests dos serviços auxiliares devem ser atualizados em PRs revisados, com nova execução do CI. A entrega de alertas, k6 e o deploy AWS ficam fora do workflow.

## Política de segurança

- A SCA compara o candidato com o SHA da base do PR. Em pushes para `main`, usa a revisão anterior. Em `ci/**`, usa a `main` do repositório original. O OSV analisa as duas revisões em uma chamada. O relatório preserva todos os avisos e registra os dois SHAs.
- Avisos em produção de gravidade alta, crítica ou desconhecida bloqueiam quando a exposição é nova. A comparação usa módulo, pacote, versão e aliases. Levar uma dependência vulnerável de teste para produção também pode bloquear. Consideramos `compile`, `runtime`, `provided` e `system` potencialmente de produção. Avisos preexistentes, de teste e de build continuam visíveis. A análise inclui processadores de anotações da árvore Maven que o CycloneDX não colocou no SBOM original.
- Erros do scanner, falhas de resolução e divergências entre SBOM, árvore Maven e resposta do OSV bloqueiam. Se o inventário de módulos Maven mudar, atualize a cobertura da CI no mesmo PR. O código bruto do scanner aparece no resumo. O CSV lista as versões de correção declaradas pelos avisos, cuja compatibilidade não foi testada. A análise cobre dependências Maven. Não mede alcançabilidade nem examina código Java ou camadas de imagens.

## Análise estática de segurança

CodeQL é viável em repositórios públicos e cobre Java. O proprietário pode avaliar o setup padrão em `main` ou um workflow próprio com build manual dos módulos. Antes de exigir o check em PRs, deve validar a aprovação de forks e o upload de SARIF com o evento `pull_request`. Não execute código de forks em `pull_request_target` com permissões elevadas. O CodeQL fica fora desta rodada. Os jobs atuais usam um token de leitura.
