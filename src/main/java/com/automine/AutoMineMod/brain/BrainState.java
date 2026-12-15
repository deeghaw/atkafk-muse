package com.automine.AutoMineMod.brain;

/**
 * Estados do cérebro do autoplay (versão Muse).
 *
 * <p>O mod original decidia tudo com condicionais soltas dentro do tick.
 * Aqui a decisão vira um estado explícito, escolhido pela
 * {@link SurvivalPolicy} a partir de um retrato simples do jogador.
 * Os reflexos rápidos (fugir de creeper, mirar o arco, não cair em buraco)
 * continuam no cliente, em tempo real; o cérebro só diz <em>o que</em>
 * fazer, não <em>como</em> apertar cada tecla.
 */
public enum BrainState {
    /** Fugir já: vida baixa com ameaça perto, ou creeper em distância de explosão. */
    ESCAPE,
    /** Parar em lugar seguro, comer e esperar a vida voltar. */
    RECOVER,
    /** Comer agora (fome/vida pedem), sem ameaça imediata. */
    EAT,
    /** Ameaça perto o bastante para lutar em defesa própria. */
    COMBAT,
    /** Caçar monstros ativamente, dentro do raio permitido pelos recursos. */
    HUNT,
    /** Andar explorando, com coleira de distância da base. */
    EXPLORE,
    /** Voltar para a base (posição onde ligou o autoplay ou base da missão). */
    RETURN_BASE,
    /** Ficar parado (missão externa pediu, ou já chegou na base). */
    IDLE
}
