# Break Scroll

App Android que conta quantos Reels você assiste no Instagram e fecha o app automaticamente quando você atinge um limite definido por sessão — uma forma de cortar o scroll infinito sem depender de força de vontade.

Este é um app de uso pessoal, feito para resolver um problema próprio — não está publicado na Play Store. Distribuir um app que lê a árvore de acessibilidade de outro app exigiria passar pela revisão de uso sensível de permissões do Google (justificar o `AccessibilityService` para um público amplo, política de privacidade, etc.), o que não compensa para uma ferramenta pensada para um único usuário.

## Como funciona

O app usa um **AccessibilityService** (API do Android originalmente criada para leitores de tela) para observar a árvore de elementos visíveis na tela do Instagram, sem precisar de nenhuma integração oficial com o app da Meta.

A cada evento de acessibilidade dentro do Instagram, o serviço:

1. Verifica se a tela atual é a seção de **Reels** (ignora feed, stories e explorar).
2. Monta um "fingerprint" do conteúdo visível — concatenação dos textos da tela (legenda, @usuário, áudio etc.), descartando contadores voláteis (curtidas, comentários) que mudam sem o reel trocar.
3. Só confirma uma troca de reel quando o mesmo fingerprint novo aparece em duas leituras consecutivas, para filtrar estados transitórios da animação do swipe.
4. A cada troca confirmada, incrementa o contador da sessão e do dia, atualiza a notificação persistente, e dispara um broadcast para a tela principal.
5. Ao atingir o limite configurado, leva o usuário para a tela inicial do Android, fechando o Instagram.

Saídas reais do Instagram (volta para o launcher, outro app) zeram a contagem da sessão; passagens rápidas por apps do sistema (bandeja de notificações, configurações rápidas) são toleradas com um pequeno debounce para não resetar a sessão à toa.

## Estrutura do projeto

```
app/src/main/
├── AndroidManifest.xml
├── java/com/camidev/breakscroll/
│   ├── MainActivity.kt                            — tela principal (status, limite, histórico)
│   ├── Constants.kt                               — constantes e configurações de tuning
│   ├── accessibility/
│   │   ├── InstagramScrollAccessibilityService.kt — detecção de troca de reel e fechamento do app
│   │   └── ScrollSessionState.kt                  — estado da sessão em memória, compartilhado com a Activity
│   └── data/
│       └── ScrollCountStore.kt                    — persistência da contagem diária e do limite (SharedPreferences)
└── res/
    ├── layout/activity_main.xml
    ├── values/strings.xml
    └── xml/accessibility_service_config.xml       — tipos de evento escutados pelo serviço
```

## Uso

1. Abra o app e toque em **Ativar serviço de acessibilidade** — isso leva às configurações de Acessibilidade do Android, onde o "Break Scroll" precisa ser ativado manualmente (exigência do sistema, não pode ser feito por código).
2. Defina o limite de reels por sessão na tela principal.
3. Use o Instagram normalmente. Uma notificação persistente mostra a contagem da sessão atual e do dia.
4. Ao atingir o limite, o Instagram é fechado automaticamente.

## Por que não tem banco de dados

Toda a persistência é feita em `SharedPreferences` (`ScrollCountStore`), guardando um JSON simples de "data → contagem do dia" e o limite configurado. Não há Room, SQLite ou backend porque:

- O volume de dados é mínimo: um inteiro por dia, sem relações, sem consultas complexas.
- É um app de uso pessoal e local — não há sincronização entre dispositivos nem necessidade de consultar os dados de outro lugar.
- `SharedPreferences` já garante a persistência entre sessões do app, que é a única exigência real aqui.

Um banco de dados adicionaria complexidade (schema, migrations, DAO) sem nenhum ganho prático para esse caso de uso.

## Stack

- Kotlin
- Android `AccessibilityService`
- SharedPreferences (persistência local, sem backend)

## Build

```bash
./gradlew installDebug
```

Requer um dispositivo/emulador conectado via `adb`.