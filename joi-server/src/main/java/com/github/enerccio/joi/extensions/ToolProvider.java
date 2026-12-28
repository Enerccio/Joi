package com.github.enerccio.joi.extensions;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;

import java.util.List;

/**
 * The functions an extension offers to her turns, asked at the start of every turn ({@code COLLECT_TOOLS}). Build them with
 * {@code FunctionDefinition.dynamic(name, description, schema, handler)}: the handler answers through its continuation, from any
 * thread, when it likes. The names are the extension's to keep apart from hers (a prefix of the extension is a good one); a name that is
 * taken already by a function of the server is not offered.
 * <p>
 * Offer the same functions, with the same descriptions and schemas, in every turn: the model reads them before her prompt, so one that
 * comes and goes or changes makes the model server read the whole prompt again. A function that has nothing to work on now (the
 * extension is not set up) fails with a message instead.
 */
@FunctionalInterface
public interface ToolProvider {

    /**
     * @param joi the assistant whose turn it is
     * @return what she may call in this turn, empty for none
     */
    List<FunctionDefinition> tools(Joi joi) throws Exception;

    /** What she may call in this turn, with the turn (its images, whether it is private); Joi calls this one. */
    default List<FunctionDefinition> tools(Joi joi, ExtensionTurn turn) throws Exception {
        return tools(joi);
    }

    /** The functions of a provider that needs the turn, see {@link ExtensionTurn}. */
    @FunctionalInterface
    interface TurnTools {

        List<FunctionDefinition> tools(Joi joi, ExtensionTurn turn) throws Exception;
    }

    /** A provider whose functions get the turn: {@code context.offerTools(ToolProvider.withTurn((joi, turn) -> ...))}. */
    static ToolProvider withTurn(TurnTools tools) {
        return new ToolProvider() {
            @Override
            public List<FunctionDefinition> tools(Joi joi) throws Exception {
                return tools.tools(joi, ExtensionTurn.NONE);
            }

            @Override
            public List<FunctionDefinition> tools(Joi joi, ExtensionTurn turn) throws Exception {
                return tools.tools(joi, turn);
            }
        };
    }
}
