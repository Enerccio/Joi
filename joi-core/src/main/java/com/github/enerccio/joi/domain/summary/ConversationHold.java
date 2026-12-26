package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.model.impl.Joi;

/**
 * Says that a conversation is not to be summarized yet, since something in it is still open (a task whose result is to come). The
 * summarizer asks every bean of this type each time it looks at an assistant; with none, only the conversation itself decides. It holds
 * back the summary of a pause: a day that ended and a conversation that grew too long are summarized all the same.
 */
public interface ConversationHold {

    /** Whether something of hers is open now. */
    boolean holds(Joi joi) throws Exception;
}
