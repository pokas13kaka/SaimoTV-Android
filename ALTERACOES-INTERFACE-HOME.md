# Redesign da tela inicial — Saimo TV

Esta alteração atualiza a composição visual da tela inicial da versão TV:

- cartões de navegação com formato vertical, acabamento translúcido e destaque de foco;
- composição horizontal com painel lateral e relógio;
- fundo escuro em tons de roxo/grafite;
- cards de continuar assistindo mantidos na tela e com as ações originais;
- ações originais de TV ao vivo, Filmes, Séries e Favoritos preservadas.

Arquivos principais alterados:
- `app/src/main/java/br/com/saimo/tv/EscolhaActivity.kt`
- `app/src/main/res/layout/activity_escolha.xml`
- `app/src/main/res/drawable/bg_escolha.xml`
- `app/src/main/res/drawable/cartao_escolha.xml`
- `app/src/main/res/drawable/bg_inicio_destaque.xml` (novo)

O menu superior global e as telas de destino não foram substituídos. Recursos como Jogos do dia, Rádios, Busca e Configurações continuam ligados ao menu global existente.
