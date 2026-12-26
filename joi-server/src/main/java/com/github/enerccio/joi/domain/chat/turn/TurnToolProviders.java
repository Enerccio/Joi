package com.github.enerccio.joi.domain.chat.turn;

import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@link TurnToolProvider}s of the application, in their order. They are looked up when they are needed and not injected: most of them
 * use services that use the chat.
 */
public class TurnToolProviders implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(TurnToolProviders.class);

    @Autowired
    private ObjectProvider<TurnToolProvider> beans;

    /** Two providers with one number would stand in the order the beans happen to be made in: the server does not start with them. */
    @Override
    public void afterSingletonsInstantiated() {
        Map<Integer, TurnToolProvider> places = new HashMap<>();
        for (TurnToolProvider provider : all()) {
            TurnToolProvider other = places.putIfAbsent(provider.order(), provider);
            if (other != null) {
                throw new IllegalStateException("Two providers of functions have the order " + provider.order() + ": "
                        + other.getClass().getName() + " and " + provider.getClass().getName());
            }
        }
    }

    /** All of them, by {@link TurnToolProvider#order()}. */
    public List<TurnToolProvider> all() {
        return beans.stream().sorted(Comparator.comparingInt(TurnToolProvider::order)).toList();
    }

    /** Has every provider add its functions; one that fails is left out (she can still talk), and a stopped turn asks no more of them. */
    public void collect(TurnControllerEvent event) {
        for (TurnToolProvider provider : all()) {
            if (event.getCancellationToken().isCancelled()) {
                return;
            }
            try {
                provider.collect(event);
            } catch (Throwable e) {
                log.warn("The functions of {} could not be offered: {}", provider.getClass().getSimpleName(), e.getMessage(), e);
            }
        }
    }

    /** The messages that follow the results of a round, see {@link TurnToolProvider#afterRound}. */
    public List<LLMChatMessage> afterRound(TurnController controller) throws Exception {
        List<LLMChatMessage> messages = new ArrayList<>();
        for (TurnToolProvider provider : all()) {
            LLMChatMessage message = provider.afterRound(controller);
            if (message != null) {
                messages.add(message);
            }
        }
        return messages;
    }
}
