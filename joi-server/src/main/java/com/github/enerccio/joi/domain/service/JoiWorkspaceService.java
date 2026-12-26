package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;

import java.util.List;

/**
 * The workspace of an assistant: a folder of files of her own (notes, drafts, what her tasks write), kept between her turns, behind the
 * platform's {@link VirtualFileSystem} (a model sees virtual paths such as {@code /notes/plot.md}, never the disk). Each assistant has
 * her own; the limits are the administrator's ({@code AssistantAppSettings}), the same for all. Her turns and her tasks use the same files
 * through the same lock.
 * <p>
 * Files and folders can be marked <b>private</b> (see {@code DESIGN.md} → Privacy mode): only a private model ({@code PrivateModel}) in
 * privacy mode sees them. Any other look of a model (an external one, or a private one with privacy mode off) does not see them, nor
 * what is below a private folder, and can't write over them ({@link Access#PUBLIC}). The marks follow the files when they are moved
 * or copied, and what she writes in privacy mode is marked.
 */
public interface JoiWorkspaceService {

    /** What a look at her files may see and does. */
    enum Access {
        /** Everything: the user (the Files tab). */
        ALL,
        /** Everything, and what is written, created, moved or copied is marked private: a private model in privacy mode. */
        PRIVATE_TURN,
        /** Everything but the private files and folders: every model outside privacy mode, and one that is not private in it. */
        PUBLIC;

        /** The access of a model: {@link #PRIVATE_TURN} for a private model in privacy mode, else {@link #PUBLIC}. */
        public static Access of(AI model, boolean privacyMode) {
            return privacyMode && PrivateModel.is(model) ? PRIVATE_TURN : PUBLIC;
        }
    }

    /** The whole workspace of the assistant, which has to be the current user's (the user's view, {@link Access#ALL}). */
    VirtualFileSystem open(Joi joi) throws Exception;

    /** The workspace as the access sees it: without the private files for {@link Access#PUBLIC}. */
    VirtualFileSystem open(Joi joi, Access access) throws Exception;

    /** The file functions of her turns and her tasks (list, read, write, append, replace, grep, move, copy, unzip, merge, delete). */
    FunctionSet fileTools(Joi joi, Access access) throws Exception;

    /**
     * {@code view_image}, for a model that sees images: it checks an image of her workspace and notes its path in {@code shown}; the
     * pictures come to the model in a message after the results of the round ({@link #shownImages}).
     */
    FunctionSet imageTools(Joi joi, Access access, ShownImages shown) throws Exception;

    /**
     * The message with the images she asked to look at since the last call (read from her workspace and scaled down for the model), null
     * when she asked for none.
     */
    LLMChatMessage shownImages(Joi joi, Access access, ShownImages shown) throws Exception;

    /** What a workspace may hold now. */
    WorkspaceLimits limits() throws Exception;

    /** Deletes every file of her workspace, and the private marks. */
    void clear(Joi joi) throws Exception;

    /** Whether the file or folder is private: it or a folder above it is marked. */
    boolean isPrivate(Joi joi, VirtualPath path) throws Exception;

    /** Whether the file or folder itself is marked private (not only a folder above it). */
    boolean isMarkedPrivate(Joi joi, VirtualPath path) throws Exception;

    /** Marks a file or folder of her workspace private, or takes the mark away. */
    void setPrivate(Joi joi, VirtualPath path, boolean on) throws Exception;

    /** The files and folders marked private, in lower case. */
    List<VirtualPath> privatePaths(Joi joi) throws Exception;
}
