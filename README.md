# 🏗️ Microservices Architecture - Java

Projeto backend desenvolvido com foco em **arquitetura de microsserviços**, aplicando na prática os principais padrões e ferramentas do ecossistema Spring Cloud, comunicação orientada a eventos com RabbitMQ, e infraestrutura como código (IaC) para deploy na AWS.

---

## 📌 Sobre o Projeto

Sistema de Autenticação, Pedidos, Pagamentos, Notificações e Inventário composto por microsserviços independentes, combinando comunicação síncrona (OpenFeign) para consultas pontuais e assíncrona (RabbitMQ) para notificação de eventos entre serviços, orquestrados por um API Gateway com Service Discovery. O projeto evoluiu de uma prova de conceito de arquitetura distribuída para um espaço de aprendizado contínuo, incorporando mensageria com garantias de consistência (idempotência, publisher confirms/returns, lock otimista) Redis para cache e controle de concorrência em tempo real, autenticação com JWT assinado em RS256 e tracing distribuído com OpenTelemetry.

---

## 🧱 Arquitetura

### Local (Desenvolvimento)

<img width="1839" height="725" alt="Diagrama-microservices drawio" src="https://github.com/user-attachments/assets/8534d61d-db38-4422-9da3-4d56acdc54f5" />


### AWS (Produção)

<img width="1234" height="524" alt="DiagramaAWS drawio" src="https://github.com/user-attachments/assets/ec25131d-7e59-474e-b3bd-b304be6f9ed8" />

> ⚠️ Os diagramas acima estão em atualização e ainda não mostram o `auth-service`. O diagrama abaixo reflete o fluxo local atual.


### Fluxo principal

1. Cliente se registra ou faz login no `auth-service` e recebe um token JWT, enviado nas próximas requisições em `Authorization: Bearer <token>`
2. Cliente cria um pedido no `pedidos-service`, que reserva o estoque de cada item no `inventario-service` via OpenFeign
3. Cliente cria um pagamento no `pagamentos-service`, que consulta o pedido via OpenFeign, calcula o valor total (quantidade × valor unitário) e guarda um snapshot dos itens e da data do pedido
4. `pagamentos-service` publica `pagamento.aguardado-pedido`; `pedidos-service` consome e atualiza o pedido para **AGUARDANDO_CONFIRMAR_PAGAMENTO**
5. Ao aprovar o pagamento, são publicadas duas mensagens no exchange `pagamentos.ex`:
   - `pagamento.aprovado`: `pedidos-service` confirma o pedido e `inventario-service` confirma a reserva
   - `pagamento.aprovado-notificacao`: `notificacoes-service` envia o e-mail de confirmação, montado apenas com os dados do evento (itens, data do pedido e valor total)
6. Ao recusar o pagamento, `pagamento.recusado` é entregue aos três consumers: `pedidos-service` cancela o pedido, `inventario-service` libera a reserva e `notificacoes-service` envia o e-mail de recusa

> As comunicações síncronas são: reserva de estoque (`pedidos-service` → `inventario-service`), consulta do pedido na criação do pagamento (`pagamentos-service` → `pedidos-service`) e consulta do pedido para o e-mail de recusa (`notificacoes-service` → `pedidos-service`).

---

## 🚀 Tecnologias

### Backend
- **Java 17**
- **Spring Boot 4.0.x** (gateway em 3.5.16)
- **Spring Cloud 2025.1.x** (gateway em 2025.0.0)
- **Spring Security + java-jwt** — autenticação stateless com JWT (RS256) e senhas com BCrypt
- **Spring Data JPA** (auth, pedidos e inventario)
- **Spring Data MongoDB** (pagamentos-service)
- **Flyway** (migrations do PostgreSQL)

### Microsserviços & Cloud
- **Spring Cloud Gateway** — ponto único de entrada local, roteamento automático
- **Netflix Eureka** — Service Discovery e registro de instâncias (ambiente local)
- **OpenFeign** — comunicação síncrona entre microsserviços
- **Resilience4j** — Circuit Breaker com fallback para tolerância a falhas
- **RabbitMQ** — mensageria assíncrona para notificação de status de pagamento, com Exchange direct, filas Quorum (replicadas), Dead Letter Queue/Exchange e retry com backoff exponencial

### Banco de Dados
- **PostgreSQL** — auth-service, inventario-service e pedidos-service (este último também no RDS na AWS)
- **MongoDB** — pagamentos-service (local e DocumentDB na AWS)

### Mensageria & Cache
- **RabbitMQ** — mensageria assíncrona (Exchange direct, filas Quorum, DLQ, retry com backoff)
- **Redis** — cache-aside de produtos e controle de concorrência em tempo real (operações atômicas, TTL, Keyspace Notifications)
- **Spring Mail** — envio de e-mail via SMTP (notificacoes-service)

### Infraestrutura (AWS)
- **AWS CDK (Java)** — Infraestrutura como Código
- **Amazon ECS + Fargate** — orquestração de containers sem servidor
- **Amazon RDS (PostgreSQL)** — banco gerenciado para pedidos-service
- **Amazon DocumentDB** — banco gerenciado compatível com MongoDB para pagamentos-ms
- **Application Load Balancer** — ponto de entrada e balanceamento de carga
- **Amazon ECR** — registry privado de imagens Docker
- **Amazon CloudWatch** — logs e monitoramento
- **Auto Scaling** — escalonamento automático baseado em CPU e memória
- **AWS VPC** — rede isolada com subnets públicas e privadas

### Observabilidade
- **Spring Boot Actuator** — health checks e exposição de métricas
- **Micrometer + Prometheus** — coleta de métricas no formato Prometheus (`/actuator/prometheus`), com histogramas de latência HTTP
- **Prometheus** — scraping periódico (5s) e armazenamento das métricas dos microsserviços de negócio
- **Grafana** — dashboard provisionado automaticamente baseado nos 4 Golden Signals (Latency, Traffic, Errors e Saturation)
- **AlertManager** — roteamento e notificação de alertas via Slack (ServiceDown, HighErrorRate, HighLatency)
- **OpenTelemetry + Jaeger** — tracing distribuído, com Collector via OTLP

### Testes de Carga
- **k6** — script de carga do fluxo completo pedido → pagamento → aprovação (`k6/load-test.js`)

### Documentação
- **SpringDoc OpenAPI (Swagger)**

---

## 📦 Estrutura do Projeto

```
microservices-architecture-java/
├── auth-service/             # MS de Autenticação (PostgreSQL + JWT)
├── pedidos-service/          # MS de Pedidos (PostgreSQL)
├── pagamentos-service/       # MS de Pagamentos (MongoDB)
├── notificacoes-service/     # MS de Notificações (RabbitMQ + Feign + SMTP)
├── inventario-service/       # MS de Inventário (PostgreSQL + Redis)
├── discovery/                # Eureka Server (ambiente local)
├── gateway/                  # Spring Cloud Gateway (ambiente local)
├── collector/                # Configuração do OpenTelemetry Collector
├── docs/                     # Tracing distribuído e troubleshooting
├── k6/load-test.js           # Script de teste de carga (k6)
├── grafana/provisioning/     # Datasource (Prometheus) e dashboards provisionados
├── alertmanager/alertmanager.yml  # Roteamento de alertas e integração com Slack
├── alert.rules.yml           # Regras de alerta do Prometheus (ServiceDown, HighErrorRate, HighLatency)
├── prometheus.yml            # Scrape targets dos microsserviços + integração com AlertManager
├── docker-compose.yml        # Observabilidade, tracing, RabbitMQ e Redis locais
└── infra/                    # Infraestrutura AWS via CDK
    ├── InfraApp.java           # Ponto de entrada — registra e envia as Stacks para a AWS
    ├── InfraStack.java         # Modelo base padrão para criação de Stacks
    ├── VpcStack.java           # Rede — VPC, subnets públicas/privadas, IGW e NAT
    ├── ClusterStack.java       # ECS Cluster — agrupamento lógico dos containers
    ├── RdsStack.java           # Banco relacional — RDS PostgreSQL para pedidos-service
    ├── DocumentDbStack.java    # Banco de documentos — DocumentDB para pagamentos-service
    ├── PedidosServiceStack.java    # ECS Fargate + ALB + Auto Scaling do pedidos-service
    └── PagamentosServiceStack.java # ECS Fargate + ALB + Auto Scaling do pagamentos-service
```

---

## 🔌 Endpoints

Localmente, os endpoints são acessados via Gateway na porta **8081**, prefixados pelo nome do serviço (ex.: `http://localhost:8081/pedidos-service/v1/pedidos`). Com exceção de registro e login, todas as requisições pelo Gateway exigem `Authorization: Bearer <token>`.

### auth-service

| Método | Endpoint | Descrição | Autenticação |
|--------|----------|-----------|--------------|
| POST | `/v1/auth/register` | Cadastrar usuário e retornar o token | Pública |
| POST | `/v1/auth/login` | Autenticar e retornar o token | Pública |
| GET | `/v1/usuarios/me` | Dados do usuário autenticado | Bearer |

```bash
curl -X POST http://localhost:8081/auth-service/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"nome":"Maria","email":"maria@exemplo.com","password":"senha-segura"}'
```

### pedidos-service

| Método | Endpoint | Descrição |
|--------|----------|-----------|
| GET | `/v1/pedidos` | Listar pedidos (paginado) |
| GET | `/v1/pedidos/{id}` | Buscar pedido por ID |
| POST | `/v1/pedidos` | Criar pedido |
| PUT | `/v1/pedidos/{id}/recusar-pagamento` | Recusar pagamento e cancelar o pedido |
| DELETE | `/v1/pedidos/{id}` | Cancelar pedido |

> Erros 400 retornados pelo `inventario-service` via Feign (ex.: estoque insuficiente) são traduzidos para uma resposta **400 Bad Request** no `pedidos-service`.

> A confirmação do pedido não é feita via endpoint — acontece pelo consumo dos eventos do RabbitMQ.

### pagamentos-service

| Método | Endpoint | Descrição |
|--------|----------|-----------|
| GET | `/v1/pagamentos` | Listar pagamentos (paginado) |
| GET | `/v1/pagamentos/{id}` | Buscar pagamento por ID |
| POST | `/v1/pagamentos` | Criar pagamento |
| PATCH | `/v1/pagamentos/{id}/aprovar` | Aprovar pagamento |
| PATCH | `/v1/pagamentos/{id}/recusar` | Recusar pagamento |
| PATCH | `/v1/pagamentos/{id}/cancelar` | Cancelar pagamento |

### inventario-service

| Método | Endpoint                              | Descrição                          |
| ------ | -------------------------------------- | ----------------------------------- |
| GET    | `/v1/produtos`                         | Listar produtos (paginado)          |
| GET    | `/v1/produtos/{id}`                    | Buscar produto por ID (cache-aside) |
| POST   | `/v1/produtos`                         | Cadastrar produto                   |
| PATCH  | `/v1/produtos/{id}`                    | Atualizar produto (parcial)         |
| POST   | `/v1/produtos/{id}/reposicao`          | Repor estoque                       |
| POST   | `/v1/produtos/{id}/reservar`           | Reservar quantidade                 |
| POST   | `/v1/produtos/{id}/confirmar`          | Confirmar reserva                   |
| POST   | `/v1/produtos/{id}/cancelar-reserva`   | Cancelar reserva                    |

> Na inicialização, o `InventarioDataSeeder` popula 20 produtos iniciais (idempotente: produtos já existentes são ignorados), usados pelo teste de carga.

---

## 🔄 Padrões Implementados

### Service Discovery
Todos os microsserviços se registram automaticamente no **Eureka Server** em ambiente local. Na AWS, o **Application Load Balancer** substitui o Eureka, roteando o tráfego para as instâncias saudáveis.

### Autenticação e Autorização (JWT RS256)
O `auth-service` é o único que possui a **chave privada** e emite os tokens (expiração de 40 minutos, com `sub` = e-mail, `user_id` e `name`). Os demais componentes validam assinatura e emissor apenas com a **chave pública**, sem consultar o `auth-service` a cada requisição.

- **Gateway**: rejeita com 401 requisições sem token válido (exceto `POST` de registro e login)
- **pedidos, pagamentos e inventario**: validam o token novamente (defesa em profundidade), liberando `GET` de `health`, `info`, `prometheus` e Swagger
- **Propagação entre serviços**: um interceptor do Feign em `pedidos-service` e `pagamentos-service` repassa o header `Authorization` nas chamadas síncronas

### Circuit Breaker
Implementado com **Resilience4j** no método `criarPagamento` do `pagamentos-service`, que depende da consulta síncrona ao pedido via OpenFeign. Configuração: janela deslizante de 3 chamadas, mínimo de 2 chamadas para avaliar e 25s em estado aberto. Em caso de falha:
- `criarPagamento` → retorna **503 Service Unavailable**

### Cache e Concorrência com Redis
Cache-aside para dados de produto (leitura ~90% mais rápida que consulta direta ao banco); operações atômicas (INCR/DECR) protegendo reservas de estoque contra concorrência; Keyspace Notifications para expiração automática de reservas não confirmadas.

### Mensageria Assíncrona (RabbitMQ)
Os eventos de pagamento são publicados em um **Exchange direct** (`pagamentos.ex`) e consumidos por filas dedicadas:

- **Filas Quorum**, replicadas entre nós do cluster para alta disponibilidade
- **Dead Letter Exchange (DLX) + Dead Letter Queue (DLQ)** nas filas do `pedidos-service`, para mensagens que falham no processamento
- **Retry com backoff exponencial** no `pedidos-service` (3 tentativas, intervalo crescente)
- Eventos levam apenas o `pedidoId`, exceto o de notificação de aprovação, que carrega o snapshot do pedido

#### Multi-consumer com Exchange Direct

| Routing key | Filas | Consumer |
|-------------|-------|----------|
| `pagamento.aguardado-pedido` | `pagamento.aguardado-pedido` | pedidos |
| `pagamento.aprovado` | `pagamento.aprovado-pedido`, `pagamento.aprovado-inventario` | pedidos, inventario |
| `pagamento.aprovado-notificacao` | `pagamento.aprovado-notificacao` | notificacoes |
| `pagamento.recusado` | `pagamento.recusado-pedido`, `pagamento.recusado-inventario`, `pagamento.recusado-notificacao` | pedidos, inventario, notificacoes |

Na aprovação, o e-mail usa um **evento próprio com os dados já incluídos** (*Event-Carried State Transfer*), eliminando a chamada ao `pedidos-service`. Como são duas publicações separadas, uma pode falhar sem a outra — ponto previsto para ser tratado com **Transactional Outbox**.

#### Garantias de consistência e tolerância a falhas

- **Ack manual e idempotência**: os consumers confirmam a mensagem só após o processamento; `pedidos-service` e `inventario-service` verificam antes se a ação já foi executada, protegendo contra reentrega (`redelivered`)
- **Publisher Confirms + Returns**: o producer recebe confirmação assíncrona de que a mensagem chegou ao Exchange (`Confirm`) e é alertado caso ela não seja roteada a nenhuma fila (`Return`), com rastreabilidade via `CorrelationData`
- **Lock Otimista (`@Version`)** na entidade `Pedido`, protegendo contra race conditions entre consumers concorrentes
- **Escalonamento dinâmico de consumers** (1 a 3 por fila, em pedidos e inventario), aumentando o throughput de processamento sob demanda

Essa migração eliminou os antigos status `APROVADO_SEM_INTEGRACAO`/`RECUSADO_SEM_INTEGRACAO`, que existiam apenas como fallback do Circuit Breaker para falhas na comunicação síncrona de notificação — problema que a mensageria resolve estruturalmente.

### Observabilidade (Actuator + Prometheus + Grafana + AlertManager)
Cada microsserviço de negócio expõe métricas via **Spring Boot Actuator** em uma **porta de gerenciamento dedicada**, separada do tráfego de negócio (que usa porta aleatória, `server.port=0`, registrada no Eureka). Os endpoints expostos são `health`, `info` e `prometheus`, e o histograma de percentis de `http.server.requests` está habilitado para permitir o cálculo de latência (p99) no Grafana.

| Serviço | Porta de métricas | Endpoint |
|---------|-------------------|----------|
| pedidos-service | `9001` | `http://localhost:9001/actuator/prometheus` |
| pagamentos-service | `9002` | `http://localhost:9002/actuator/prometheus` |
| inventario-service | `9003` | `http://localhost:9003/actuator/prometheus` |
| notificacoes-service | `9004` | `http://localhost:9004/actuator/prometheus` |
| auth-service | `9005` | `http://localhost:9005/actuator/prometheus` |

O **Prometheus** (`prometheus.yml`) faz scrape dessas portas a cada 5s via `host.docker.internal`, rotulando cada alvo com `application=<nome-do-serviço>`, o que permite filtrar por serviço no Grafana. O **Grafana** sobe com o datasource Prometheus e o dashboard *Microservices Golden Signals Overview* já provisionados (`grafana/provisioning/`), com painéis de:

- **Tráfego** (req/s), **taxa de erros** e **latência p99**
- **JVM**: heap/non-heap, threads, GC (pausas e pressão), CPU e uptime
- **Logs**: eventos por nível

> `discovery` e `gateway` ainda não expõem métricas. O `auth-service` expõe a porta `9005`, mas ainda não está no `prometheus.yml`.

O **AlertManager** recebe os alertas disparados pelo Prometheus (`alert.rules.yml`) e os notifica em um canal do **Slack**, configurado via `alertmanager/alertmanager.yml` (webhook definido na variável de ambiente `SLACK_WEBHOOK_URL`). Regras ativas:

| Alerta | Condição | Severidade |
|--------|----------|------------|
| `ServiceDown` | `up == 0` por 2 minutos | critical |
| `HighErrorRate` | taxa de erros 5xx > 5% em 1 minuto | warning |
| `HighLatency` | latência p95 > 1s em 1 minuto | warning |

### Tracing Distribuído (OpenTelemetry + Jaeger)
Os serviços de pedidos, pagamentos, notificações e inventário são instrumentados com o **Java Agent do OpenTelemetry**; os traces vão por OTLP para o **Collector**, que os repassa ao **Jaeger**. O contexto (`traceparent`) é propagado automaticamente nas chamadas HTTP e, no RabbitMQ, injetado pelo publisher do `pagamentos-service` e extraído pelo consumer do `pedidos-service`.

- [Exemplos de traces](docs/images/docs-images.md)
- [Troubleshooting: N+1 em `GET /v1/pedidos`](docs/troubleshooting/n-plus-one-pedidos.md), identificado pelo Jaeger e corrigido com `JOIN FETCH`

### Teste de Carga (k6)
O script `k6/load-test.js` simula o fluxo completo pelo Gateway (`localhost:8081`): cria um pedido com um produto aleatório, cria o pagamento, aprova-o e faz uma consulta GET aleatória (pedidos, pagamentos ou produtos), com *think time* de 1 a 3s e `check`s de status em cada etapa.

> ⚠️ O script ainda não envia o token JWT, então as requisições são rejeitadas com **401** pelo Gateway até que ele seja atualizado.

| Estágio | Duração | Usuários virtuais |
|---------|---------|-------------------|
| Ramp-up | 30s | 0 → 10 |
| Carga sustentada | 1m | 10 |
| Ramp-down | 30s | 10 → 0 |

```bash
k6 run k6/load-test.js
```

### Consistência Distribuída
Cada microsserviço possui seu próprio banco de dados. A comunicação de consulta é síncrona (OpenFeign, com fallback); a notificação de mudança de estado é assíncrona (RabbitMQ), desacoplando os serviços no tempo.

### Auto Scaling (AWS)
Escalonamento automático baseado em métricas:
- **CPU > 70%** → sobe novas instâncias
- **Memória > 65%** → sobe novas instâncias
- Mínimo: 1 instância | Máximo: 3 instâncias

---

## ⚙️ Como Executar Localmente

### Pré-requisitos
- Java 17+
- PostgreSQL (bancos `auth_service`, `pedidos_ms` e `inventario_service`)
- MongoDB
- RabbitMQ
- Redis
- Maven
- Docker (para RabbitMQ, Redis e a stack de observabilidade via `docker compose`)
- OpenSSL (para gerar as chaves RSA)
- k6 (opcional, para o teste de carga)

### Chaves RSA (JWT)
A chave privada não é versionada, então gere um par novo após clonar o repositório. A chave pública precisa ser a mesma em todos os componentes que validam o token:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 \
  -out auth-service/src/main/resources/keys/private_key.pem
openssl pkey -in auth-service/src/main/resources/keys/private_key.pem -pubout \
  -out auth-service/src/main/resources/keys/public_key.pem

for s in gateway pedidos-service pagamentos-service inventario-service; do
  cp auth-service/src/main/resources/keys/public_key.pem $s/src/main/resources/keys/
done
```

Os caminhos podem ser sobrescritos com `JWT_PRIVATE_KEY_PATH` e `JWT_PUBLIC_KEY_PATH`.

### Variáveis de ambiente (auth, pedidos e inventario)
```
SPRING_DATASOURCE_USERNAME=seu_usuario
SPRING_DATASOURCE_PASSWORD=sua_senha
```

### Variáveis de ambiente (RabbitMQ — pedidos, pagamentos, notificacoes e inventario)
```
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USERNAME=seu_usuario
RABBITMQ_PASSWORD=sua_senha
```

### Variáveis de ambiente (notificacoes-service — SMTP)
```
GMAIL_USERNAME=seu_email@gmail.com
GMAIL_PASSWORD=sua_senha_de_app
```
Podem ser definidas em `notificacoes-service/.env`. Por enquanto, os e-mails são enviados para o próprio `GMAIL_USERNAME`.

### Variáveis de ambiente (AlertManager — Slack)
```
SLACK_WEBHOOK_URL=https://hooks.slack.com/services/seu/webhook/url
```

### Ordem de inicialização
1. **RabbitMQ** e **Redis**, além do PostgreSQL e MongoDB
2. **discovery** — Eureka Server (`localhost:8761`)
3. **auth-service**
4. **inventario-service**
5. **pedidos-service**
6. **pagamentos-service**
7. **notificacoes-service**
8. **gateway** — API Gateway (`localhost:8081`)

```bash
docker compose up -d rabbitmq redis

# habilita a expiração de reservas (Keyspace Notifications)
docker compose exec redis redis-cli config set notify-keyspace-events Ex

# em um terminal para cada serviço, na ordem acima
cd discovery && ./mvnw spring-boot:run
```

### Observabilidade local
Com os microsserviços em execução, suba a stack de monitoramento:

```bash
docker compose up -d prometheus grafana alertmanager opentelemetry-collector jaeger
```

Para gerar traces, baixe o [OpenTelemetry Java Agent](https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases) em `opentelemetry/` (pasta ignorada pelo Git) e inicie cada serviço instrumentado com:

```bash
./mvnw spring-boot:run \
  -Dspring-boot.run.jvmArguments="-javaagent:$PWD/../opentelemetry/opentelemetry-javaagent.jar -Dotel.service.name=pedidos-service"
```

| Ferramenta | URL | Observação |
|------------|-----|------------|
| Prometheus | `http://localhost:9090` | Em *Status > Targets* confira se os 4 serviços estão `UP`; em *Alerts*, veja as regras ativas |
| Grafana | `http://localhost:3000` | Login padrão `admin` / `admin`; o dashboard já vem provisionado |
| AlertManager | `http://localhost:9093` | Exige `SLACK_WEBHOOK_URL` definida para notificar o canal `#alertas` no Slack |
| Jaeger | `http://localhost:16686` | Busca e visualização dos traces |
| RabbitMQ Management | `http://localhost:15672` | Disponível ao subir o serviço `rabbitmq` do compose |

---

## ☁️ Deploy na AWS

> ⚠️ A infraestrutura cobre apenas `pedidos-service` e `pagamentos-service` e não acompanhou a evolução recente (sem RabbitMQ, `inventario-service` ou `auth-service`), portanto o fluxo completo hoje funciona apenas localmente.

### Pré-requisitos
- AWS CLI configurado
- AWS CDK instalado (`npm install -g aws-cdk`)
- Docker Desktop

### Bootstrap (apenas na primeira vez)
```bash
cdk bootstrap aws://ACCOUNT_ID/us-east-1
```

### Deploy
```bash
cd infra
cdk deploy --all \
  --parameters MsRdsPedidos:DbPassword=sua_senha \
  --parameters MsDocumentDb:dbPasswordDocdb=sua_senha
```

### Destruir recursos
```bash
cdk destroy --all
```

⚠️ Sempre destrua os recursos após os estudos para evitar cobranças desnecessárias.

---

## 👨‍💻 Autor

Desenvolvido por **Gabriel Martins**

[![LinkedIn](https://go-skill-icons.vercel.app/api/icons?i=linkedin)](https://www.linkedin.com/in/josé-martins-3b8491320)
[![GitHub](https://go-skill-icons.vercel.app/api/icons?i=github)](https://github.com/Martins20321)
