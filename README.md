# Spring AI: Spring 서비스에 챗봇·RAG·MCP 도입하기

Spring AI를 활용해 기존 Spring 서비스에 **챗봇 → RAG → MCP**를 단계적으로 도입하는 실습 프로젝트

## 진행 현황

- [x] **챗봇**: OpenAI, Ollama 모델 연동
  - [x] `content()`로 텍스트 응답 받기
  - [x] `ChatResponse`로 메타데이터 포함 응답 받기
  - [x] `stream()`으로 스트리밍 응답 받기
  - [x] Advisors로 대화 메모리·로깅을 추가한 CLI 챗봇
  - [x] `conversationId`별 대화 메모리를 적용한 스트리밍 `ChatService`
  - [x] `ChatService`를 재사용한 스트리밍 CLI 챗봇
- [ ] **RAG**: 문서 기반 검색 증강 생성
- [ ] **MCP**: Model Context Protocol 연동

## 기술 스택

- Java / Spring Boot
- Spring AI
- Gradle
- LLM
  - OpenAI: `gpt-4o-mini`
  - Ollama: `Qwen2.5-1.5B-Instruct` (GGUF)

## 프로젝트 구조

```
src/main/java/com/jscode/chat
├── ChatApplication.java
└── controller
    └── ChatController.java
```

## 실행 방법

### 1. OpenAI API 키 설정

API 키는 코드에 직접 작성하지 않고 환경변수로 주입

```bash
export OPENAI_API_KEY=sk-...
```

IntelliJ 실행 시 **Run Configuration → Environment variables**에 `OPENAI_API_KEY` 추가

### 2. Ollama 실행 (로컬 모델 사용 시)

[Ollama](https://ollama.com) 설치 후 실행

```bash
ollama serve
```

`pull-model-strategy: when_missing` 설정으로 모델이 없을 경우 애플리케이션 시작 시 자동 다운로드

### 3. 애플리케이션 실행

```bash
./gradlew bootRun
```

## 설정 (`application.yaml`)

```yaml
spring:
  ai:
    openai:
      api-key: ${OPENAI_API_KEY}
      chat:
        model: gpt-4o-mini
    ollama:
      init:
        pull-model-strategy: when_missing
      chat:
        model: hf.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF
```

## 응답 방식

`ChatClient`는 응답을 받는 방식에 따라 결과 타입이 달라진다.

| 호출 방식 | 반환 타입 | 특징 |
| --- | --- | --- |
| `.call().content()` | `String` | 완성된 답변 텍스트만 반환 |
| `.call().chatResponse()` | `ChatResponse` | 답변 + 메타데이터(모델명, 토큰 사용량 등) 반환 |
| `.stream().content()` | `Flux<String>` | 생성되는 대로 조각(토큰) 단위로 반환 |

### 1. content(): 텍스트 응답

`/ai`

```java
@GetMapping("/ai")
public String generation(String userPrompt) {
    return this.chatClient.prompt()
            .user(userPrompt)   // 사용자 메시지 전달
            .call()             // 모델 호출 (답변이 끝까지 생성될 때까지 대기)
            .content();         // 답변 텍스트만 추출
}
```

- 가장 기본적인 호출 방식으로, 모델의 답변을 **단순한 `String`**으로 반환
- 답변이 완성된 뒤 한 번에 전달되며, 메타데이터는 포함되지 않음
- 답변 텍스트만 필요할 때 사용

### 2. ChatResponse: 메타데이터 포함 응답

`/cr`

```java
@GetMapping(value = "/cr", produces = MediaType.APPLICATION_JSON_VALUE)
public @Nullable ChatResponse chatResponse(String userPrompt) {
    return this.chatClient.prompt()
            .user(userPrompt)
            .call()
            .chatResponse();
}
```

- `.content()`가 답변 문자열만 주는 것과 달리, `ChatResponse`는 답변과 함께 **메타데이터**를 담고 있음
  - `result.output`: 모델이 생성한 답변 메시지
  - `metadata`: 사용한 모델명, 토큰 사용량(`promptTokens`, `completionTokens`, `totalTokens`) 등
- 토큰 사용량 모니터링, 비용 계산, 로깅 등에 활용
- `APPLICATION_JSON_VALUE`로 응답하므로 객체가 JSON으로 직렬화되어 전달됨

### 3. Stream: 스트리밍 응답

`/st`

```java
@GetMapping(value = "/st", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public Flux<String> stream(String userPrompt) {
    return this.chatClient.prompt()
            .user(userPrompt)
            .stream()
            .content();
}
```

- `call()`은 답변이 끝까지 생성된 뒤 한 번에 반환하지만, `stream()`은 **생성되는 대로 조각(토큰) 단위로** 반환
  - 예: `"스프링"` → `" AI는"` → `" 자바"` → `" 기반의"` ...
- 반환 타입 `Flux<T>`: Project Reactor의 타입으로, 0개 이상의 데이터가 시간에 걸쳐 비동기로 도착하는 흐름 (단일 값은 `Mono<T>`)
- `TEXT_EVENT_STREAM_VALUE`(SSE, Server-Sent Events)로 응답하면 연결을 유지한 채 조각이 도착할 때마다 클라이언트에 바로 전달됨
- 첫 글자가 뜨는 시간이 짧아져 채팅 UI의 체감 속도가 좋아짐
- 메타데이터까지 스트림으로 받으려면 `.content()` 대신 `.chatResponse()` 사용 → `Flux<ChatResponse>`

#### call() vs stream() 언제 쓰나?

- **stream()**: 사용자가 답변을 기다리는 채팅 화면
- **call()**: 완성된 결과가 있어야 다음 단계로 넘어갈 수 있는 작업 (JSON 파싱, DB 저장 등)

## CLI 챗봇: Advisors로 메모리·로깅 추가하기

터미널에서 대화하는 챗봇에 **Advisors**를 붙여 이전 대화를 기억하고, 모델에 전달되는 요청·응답을 로그로 확인한다.

### 전체 구조

```
CLI Chatbot → Advisors (Chat Memory, Simple Logger) → Prompts → Chat Model → Ollama (Qwen)
```

| 구성 요소 | 역할 |
| --- | --- |
| CLI Chatbot | 터미널에서 사용자 입력을 받아 `ChatClient`로 전달 |
| Advisors | 모델 호출 전후에 요청·응답을 가로채 가공하는 중간 처리 계층 |
| Chat Memory | 이전 대화를 저장하고 다음 요청 프롬프트에 붙여 줌 |
| Simple Logger | 모델에 전달되는 요청과 응답을 로그로 출력 |
| Prompts | 모델에 전달되는 최종 메시지 묶음 (System / User / Assistant 메시지) |
| Chat Model | 실제 LLM API를 호출하는 인터페이스 (`ChatModel`) |
| Ollama + Qwen | 로컬에서 실행되는 LLM 서버와 모델 |

### 1. CLI Chatbot

```java
@Bean
CommandLineRunner cli(ChatClient chatClient) {
    return args -> {
        Scanner scanner = new Scanner(System.in);
        String conversationId = UUID.randomUUID().toString();   // 대화 세션 구분용 ID

        while (true) {
            System.out.print("\nUSER: ");
            String input = scanner.nextLine();
            if ("exit".equalsIgnoreCase(input)) break;

            String answer = chatClient.prompt()
                    .user(input)
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .call()
                    .content();

            System.out.println("ASSISTANT: " + answer);
        }
    };
}
```

- `CommandLineRunner`: 애플리케이션 시작 후 실행되는 코드로, 웹 서버 없이 터미널에서 바로 대화 가능
- `conversationId`: 메모리에서 **어떤 대화의 히스토리인지** 구분하는 키
  - 같은 ID로 요청하면 이전 대화가 이어지고, ID가 바뀌면 새 대화로 취급됨

### 2. Advisors

```java
@Bean
ChatClient chatClient(ChatClient.Builder builder, ChatMemory chatMemory) {
    return builder
            .defaultAdvisors(
                    MessageChatMemoryAdvisor.builder(chatMemory).build(),   // 대화 메모리
                    new SimpleLoggerAdvisor()                               // 요청·응답 로깅
            )
            .build();
}
```

- `ChatClient` 요청이 모델에 도달하기 전·후에 끼어들어 동작하는 **인터셉터(필터 체인)** 개념
  - **before**: 요청(프롬프트)을 수정 → 히스토리 추가, 검색 결과 추가(RAG) 등
  - **after**: 응답을 가공하거나 저장 → 대화 저장, 로깅 등
- `defaultAdvisors()`로 등록하면 모든 요청에 공통 적용, 요청마다 `.advisors()`로 추가·파라미터 전달도 가능

#### 실행 순서: 양파 구조

```
요청 → [Memory before] → [Logger before] → Chat Model
응답 ← [Memory after]  ← [Logger after]  ← Chat Model
```

- 그림에서는 `Advisors → Prompts → Chat Model` 한 방향으로 보이지만, 실제로는 Advisor가 모델 호출을 **감싸는** 구조라 응답은 역순으로 다시 통과함
- 순서는 `getOrder()` 값으로 결정되며, **값이 작을수록** 요청 시 먼저, 응답 시 나중에 실행
- Logger가 Memory보다 뒤에 있어야 **히스토리가 붙은 최종 프롬프트**를 로그로 확인할 수 있음
  - 기본값 기준 `MessageChatMemoryAdvisor`가 `SimpleLoggerAdvisor`보다 먼저 실행됨

#### Chat Memory

```java
@Bean
ChatMemory chatMemory() {
    return MessageWindowChatMemory.builder()
            .maxMessages(20)   // 최근 20개 메시지만 유지
            .build();
}
```

- LLM은 **상태가 없음(stateless)** → 이전 대화를 기억하지 못함
- `MessageChatMemoryAdvisor`가 매 요청마다 히스토리를 프롬프트에 다시 넣어 주기 때문에 대화를 기억하는 것처럼 보임
  - **before**: `conversationId`에 해당하는 이전 메시지를 꺼내 프롬프트에 추가
  - **after**: 이번 질문과 모델 답변을 메모리에 저장
- `MessageWindowChatMemory`: 최근 N개 메시지만 유지 → 대화가 길어져도 토큰 비용·컨텍스트 길이 제한
- 기본 저장소는 `InMemoryChatMemoryRepository`(서버 메모리)
  - 재시작 시 대화가 사라지므로, 운영 환경에서는 `JdbcChatMemoryRepository` 등 외부 저장소 사용

#### Simple Logger

```yaml
logging:
  level:
    org.springframework.ai.chat.client.advisor: DEBUG
```

- 모델에 전달되는 **요청(프롬프트)과 응답**을 그대로 로그로 출력
- `DEBUG` 레벨로 동작하므로 위 로깅 설정이 있어야 출력됨
- 같은 `conversationId`로 여러 번 질문하면 로그에서 프롬프트에 히스토리가 쌓이는 과정을 확인할 수 있음

### 3. Prompts

```java
// ChatClient 내부에서 최종적으로 만들어지는 Prompt의 형태
new Prompt(List.of(
        new SystemMessage("너는 친절한 Spring AI 도우미야"),   // 역할·규칙
        new UserMessage("Spring AI가 뭐야?"),                 // 이전 질문 (Memory가 추가)
        new AssistantMessage("Spring AI는 ..."),              // 이전 답변 (Memory가 추가)
        new UserMessage("그럼 RAG는?")                         // 현재 질문
));
```

- 모델에 전달되는 **메시지 목록 + 옵션(`ChatOptions`)**의 묶음
- 메시지 종류
  - `SystemMessage`: 모델의 역할·말투·규칙 지정 (`.system()`, `.defaultSystem()`)
  - `UserMessage`: 사용자 입력 (`.user()`)
  - `AssistantMessage`: 모델의 이전 답변
- `.user()`로 넣은 메시지에 Advisor들이 내용을 덧붙여 최종 Prompt가 완성됨

### 4. Chat Model

- 실제 LLM API를 호출하는 Spring AI의 인터페이스 (`ChatModel`)
- `OllamaChatModel`, `OpenAiChatModel` 등 구현체만 바뀌고 `ChatClient` 코드는 그대로 유지
  - 의존성과 `application.yaml` 설정만으로 모델 교체 가능
- `ChatClient`는 `ChatModel`을 감싼 고수준 API로, Advisors·Prompt 구성 같은 편의 기능 제공

### 5. Ollama + Qwen

- **Ollama**: 로컬 PC에서 LLM을 실행하는 서버 (기본 주소 `http://localhost:11434`)
  - API 키·비용 없이 오프라인으로 실습 가능
- **Qwen2.5-1.5B-Instruct**: Alibaba의 오픈소스 모델로, 1.5B 파라미터의 가벼운 모델
  - `Instruct`: 대화·지시 수행에 맞게 튜닝된 버전
  - `GGUF`: 로컬 실행용으로 경량화(양자화)된 모델 파일 형식
- 작은 모델이라 답변 품질은 OpenAI 모델보다 낮지만, Advisor·메모리 동작 확인 같은 구조 실습에는 충분함

## ChatService: 대화 메모리를 적용한 스트리밍 서비스

CLI 챗봇에서 실습한 Advisor·메모리 구조를 **서비스 계층**으로 옮겨, 여러 사용자가 각자의 대화를 이어갈 수 있는 스트리밍 챗봇을 만든다.

```java
@Service
public class ChatService {

    private final ChatClient chatClient;

    public ChatService(ChatClient.Builder chatClientBuilder, Advisor[] advisor) {
        this.chatClient = chatClientBuilder.defaultAdvisors(advisor).build();
    }

    public Flux<String> stream(Prompt prompt, String conversationId) {
        return prepareRequest(prompt, conversationId)
                .stream()
                .content();
    }

    private ChatClient.ChatClientRequestSpec prepareRequest(Prompt prompt, String conversationId) {
        return chatClient
                .prompt(prompt)
                .advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID, conversationId));
    }
}
```

### 왜 대화 메모리가 필요한가?

LLM API는 상태가 없어서(stateless) 요청할 때마다 처음 만나는 사람처럼 반응한다.

```
USER: 내 이름은 영진이야
AI:   안녕하세요, 영진님!
USER: 내 이름이 뭐야?
AI:   모르겠어요.   ← 이전 대화를 기억하지 못함
```

기억하는 것처럼 보이게 하려면 **이전 대화를 매번 프롬프트에 함께 보내야** 하며, 이 작업을 Advisor(`MessageChatMemoryAdvisor`)가 대신 처리한다.

### 1. 생성자: Advisor 빈 일괄 등록

```java
public ChatService(ChatClient.Builder chatClientBuilder, Advisor[] advisor) {
    this.chatClient = chatClientBuilder.defaultAdvisors(advisor).build();
}
```

- `Advisor[]`로 주입받으면 스프링 컨테이너에 등록된 **모든 `Advisor` 빈**이 배열로 들어옴
- `defaultAdvisors()`로 등록했기 때문에 이 `ChatClient`의 모든 요청이 자동으로 Advisor를 거침
- Advisor 빈은 별도 설정 클래스에서 등록

```java
@Bean
public Advisor chatMemoryAdvisor(ChatMemory chatMemory) {
    return MessageChatMemoryAdvisor.builder(chatMemory).build();
}
```

- Advisor를 추가하고 싶으면 빈만 하나 더 등록하면 되고, `ChatService` 코드는 수정할 필요 없음
- 실행 순서는 배열 순서가 아니라 각 Advisor의 `getOrder()` 값으로 결정됨

### 2. prepareRequest: 요청마다 대화방 번호 지정

```java
.advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID, conversationId))
```

- 여러 사용자가 동시에 대화하면 **누구의 대화 기록을 꺼낼지** 구분해야 함
- 요청마다 `conversationId`를 Advisor 파라미터로 넘겨, 해당 대화의 기록만 조회·저장하도록 함
  - `conversationId = "user-1"` → user-1의 기록만 꺼냄
  - `conversationId = "user-2"` → user-2의 기록만 꺼냄
- 메신저에서 채팅방마다 대화 내용이 따로 저장되는 것과 같은 개념

### 3. stream: 메모리 + 스트리밍

```java
return prepareRequest(prompt, conversationId).stream().content();
```

- 앞에서 실습한 스트리밍 방식(`Flux<String>`)으로 응답
- 요청 준비 과정(`prepareRequest`)을 별도 메서드로 분리
  - 나중에 `call()` 버전을 추가해도 같은 준비 과정(메모리 설정)을 재사용 가능

### 전체 흐름

```
1. stream(prompt, "user-1") 호출
2. Advisor(before): "user-1"의 이전 대화를 ChatMemory에서 조회
3. [이전 대화 + 새 질문]을 합쳐 LLM에 전송
4. LLM 응답이 스트리밍으로 전달됨
5. Advisor(after): 이번 질문과 답변을 "user-1" 기록에 저장
```

### CLI 챗봇과의 차이

| 구분 | CLI 챗봇 | ChatService |
| --- | --- | --- |
| 사용 환경 | 터미널 (사용자 1명) | 웹 서비스 (여러 사용자) |
| `conversationId` | 실행 시 `UUID`로 한 번 생성해 고정 | 호출하는 쪽에서 요청마다 전달 |
| Advisor 등록 | `ChatClient` 빈에 직접 나열 | 등록된 `Advisor` 빈을 배열로 일괄 주입 |
| 응답 방식 | `call()` | `stream()` |

## 스트리밍 CLI 챗봇: ChatService 재사용하기

앞에서 만든 `ChatService`를 터미널 챗봇에 연결해, 답변이 **한 글자씩 타이핑되듯** 출력되는 CLI 챗봇을 만든다.

```java
@Configuration
public class CliConfig {

    @ConditionalOnProperty(prefix = "spring.application", name = "cli", havingValue = "true")
    @Bean
    // 애플리케이션 구동이 끝난 직후 단 한 번 자동으로 실행
    public CommandLineRunner cli(@Value("${spring.application.name}") String applicationName,
                                 ChatService chatService) {
        return args -> {
            // 1. 스프링 기본 로그 끄기 (채팅에 방해되지 않도록)
            LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
            context.getLogger("ROOT").detachAppender("CONSOLE");

            System.out.println("=======================================");
            System.out.println("🤖 [" + applicationName + "] CLI 챗봇을 시작합니다!");
            System.out.println("   (종료하려면 'exit' 또는 'quit' 입력)");
            System.out.println("=======================================");

            try (Scanner scanner = new Scanner(System.in)) {
                while (true) {
                    System.out.print("\nUSER: ");
                    String userMessage = scanner.nextLine();

                    // 2. 대화 종료 조건
                    if (userMessage.equalsIgnoreCase("exit") || userMessage.equalsIgnoreCase("quit")) {
                        System.out.println("대화를 종료합니다. 안녕히 계세요!");
                        break;
                    }

                    System.out.print("ASSISTANT: ");

                    // 3. 스트리밍 처리: Flux를 Iterable로 바꿔 for-each로 토큰을 하나씩 출력
                    Iterable<String> chatStream = chatService.stream(new Prompt(userMessage), "cli").toIterable();

                    for (String token : chatStream) {
                        System.out.print(token);   // 줄바꿈 없이 이어 출력 → 타이핑 효과
                    }
                    System.out.println();          // 답변이 끝나면 줄바꿈
                }
            }
        };
    }
}
```

### 1. @ConditionalOnProperty: CLI 모드 켜고 끄기

```yaml
spring:
  application:
    name: chat
    cli: true   # true일 때만 CLI 챗봇 실행
```

- 설정값이 `true`일 때만 `CommandLineRunner` 빈이 등록됨
- 값이 없거나 `false`면 빈이 만들어지지 않아, 같은 프로젝트를 **웹 서버 모드**로 그대로 실행 가능
- 코드 수정 없이 설정만으로 실행 모드를 전환할 수 있음
  - 예: `./gradlew bootRun --args='--spring.application.cli=true'`

### 2. CommandLineRunner: 구동 직후 한 번 실행

- 스프링 컨텍스트가 **모두 준비된 뒤**, `SpringApplication.run()`이 끝나기 직전에 한 번 실행됨
  - 그래서 이 안에서 `ChatService` 같은 빈을 바로 주입받아 사용할 수 있음
- `@Value("${spring.application.name}")`: 설정 파일의 애플리케이션 이름을 주입받아 시작 문구에 출력

### 3. 콘솔 로그 끄기

```java
LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
context.getLogger("ROOT").detachAppender("CONSOLE");
```

- 스프링 부트의 기본 로거(Logback)에서 **콘솔 출력(appender)**을 떼어 냄
- 채팅 중간에 스프링 로그가 섞여 출력되는 것을 막아 대화 화면을 깔끔하게 유지
- 콘솔 출력 자체를 끄는 것이므로 `SimpleLoggerAdvisor`의 로그도 터미널에 보이지 않음

### 4. Flux.toIterable(): 스트림을 반복문으로 꺼내기

```java
Iterable<String> chatStream = chatService.stream(new Prompt(userMessage), "cli").toIterable();
```

- `Flux`는 비동기 흐름이라 그대로는 `for` 문으로 순회할 수 없음
- `toIterable()`로 바꾸면 **토큰이 도착할 때마다 하나씩 꺼내 쓰는 블로킹 반복문**이 됨
  - 다음 토큰이 올 때까지 기다렸다가 출력 → 생성되는 대로 한 글자씩 화면에 표시
- `System.out.print()`(줄바꿈 없음)로 이어 붙여 출력하고, 답변이 끝나면 `println()`으로 줄바꿈
- CLI처럼 **입력 → 출력을 순서대로 처리하는 환경**에서 쓰기 좋은 방식
  - 웹(WebFlux) 요청 처리 스레드에서는 블로킹이 되므로 사용하지 않고, `Flux`를 그대로 반환

### 5. conversationId 고정: "cli"

- CLI는 사용자가 한 명이므로 `conversationId`를 `"cli"`로 고정
- 같은 ID로 계속 요청하므로 실행 중에는 이전 대화가 이어짐
- 메모리가 서버 메모리(`InMemory`)에 저장되므로, 애플리케이션을 재시작하면 대화가 초기화됨

### 전체 흐름

```
1. spring.application.cli=true → CommandLineRunner 빈 등록
2. 애플리케이션 구동 완료 → CLI 챗봇 시작 (콘솔 로그 끔)
3. 사용자 입력 → chatService.stream(prompt, "cli")
4. Advisor가 "cli" 대화 기록을 붙여 LLM 호출
5. 응답 토큰을 toIterable()로 하나씩 받아 터미널에 출력
6. exit / quit 입력 시 종료
```

### 처음 만든 CLI 챗봇과의 차이

| 구분 | 처음 만든 CLI 챗봇 | 스트리밍 CLI 챗봇 |
| --- | --- | --- |
| 호출 대상 | `ChatClient` 직접 호출 | `ChatService` 재사용 |
| 응답 방식 | `call()`: 답변 완성 후 한 번에 출력 | `stream()`: 토큰 단위로 타이핑하듯 출력 |
| `conversationId` | 실행 시 `UUID` 생성 | `"cli"`로 고정 |
| 실행 조건 | 항상 실행 | `spring.application.cli=true`일 때만 실행 |
| 로그 | 콘솔에 함께 출력 | 콘솔 로그 끔 |
