package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.repository.ModelRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

import java.io.File;
import java.util.List;
import java.util.Map;

/** The 3D models of a user (what bodies are made of). */
public interface ModelService extends ExtendableService<Model, ModelRepository> {

    /** The models of the current user, by name. */
    List<Model> findAllByName() throws Exception;

    /**
     * The current user's folder of resources, where an upload streams into ({@link ModelFiles#uploadFile}): models can
     * be large, so they are never held in memory. Asked in the UI thread; the upload runs in its own request.
     */
    File uploadFolder() throws Exception;

    /**
     * Makes the uploaded file the model's: a resource of the current user (linked to the model), with the format and
     * the main file read from it. The resource the model had before is deleted. A model without a name is named after
     * the file. The model is saved (created when it is new).
     *
     * @param file     an uploaded file in the {@link #uploadFolder}
     * @param fileName the name of the user's file
     * @return the saved model
     * @throws IllegalArgumentException when the file is not a model, nor a zip with one (the file is deleted)
     */
    Model attach(Model model, File file, String fileName) throws Exception;

    /** The model's file, null when it has none. */
    File file(Model model) throws Exception;

    /**
     * Makes the VRM a conversion wrote the model's converted file: a resource of the current user linked to the model,
     * in place of the one before (deleted). Sets the size and the time of the conversion; the caller saves the model.
     *
     * @param vrm a file in the {@link #uploadFolder}
     */
    void attachConverted(Model model, File vrm) throws Exception;

    /**
     * Writes the model's spring chains ({@link Model#getSpringChains()}, guessed when it has none) into its converted
     * VRM: a new file in place of the old one. The look doesn't change, so snapshots and a description that were current
     * stay current. The applied chains are kept ({@link Model#getAppliedSpringChains()}).
     *
     * @return the saved model
     * @throws IllegalStateException when the model has no converted VRM
     * @throws java.io.IOException   when the VRM is not a VRM 1.0
     */
    Model applySprings(Model model) throws Exception;

    /** The converted VRM of the model, null when it has none. */
    File convertedFile(Model model) throws Exception;

    /**
     * The VRM a body shows of the model: the converted one, else the upload when it is a .vrm or a .glb itself; null
     * when it has none ({@link Model#renderable()}). Its format is {@link #bodyFormat}.
     */
    File bodyFile(Model model) throws Exception;

    /** The hash (SHA-256) of the {@link #bodyFile}, null when there is none. */
    String bodyHash(Model model) throws Exception;

    /** The format of the {@link #bodyFile}: VRM when converted, else the upload's. */
    ModelFormat bodyFormat(Model model);

    /**
     * Stores the snapshots the renderer took of the model's VRM as image resources of the user, in place of the ones
     * before, with the hash of the VRM they are of.
     *
     * @param shots the shot ({@code full-front}, {@code part:<toggle id>:shown}) → the JPEG
     * @return the saved model
     */
    Model storeSnapshots(Model model, Map<String, byte[]> shots) throws Exception;

    /**
     * Makes an uploaded image one of the model's references (images the user gave, for the description).
     *
     * @param file an uploaded file in the {@link #uploadFolder}
     * @return the saved model
     * @throws IllegalArgumentException when it is not a PNG, JPEG or WebP image (the file is deleted)
     */
    Model addReference(Model model, File file, String fileName) throws Exception;

    /** Removes a reference image; returns the saved model. */
    Model removeReference(Model model, String resourceId) throws Exception;

    /** The file of a snapshot or a reference of the model, null when it is not one of the model's. */
    File imageFile(Model model, String resourceId) throws Exception;

    /**
     * Reads what the model can do from its VRM (the converted one, else the uploaded .vrm or .glb) into
     * {@link Model#getCapabilities()}; the caller saves the model. Nothing changes when it has no such file or the
     * file can't be read.
     *
     * @return whether they were read
     */
    boolean readCapabilities(Model model) throws Exception;

    /**
     * What a {@code .joim} of the model holds besides its VRM ({@code JoimMetadata}), without the time it is written;
     * null when the model has no VRM ({@link #bodyFile}).
     */
    com.google.gson.JsonObject exportMetadata(Model model) throws Exception;

    /** The fingerprint of what a {@code .joim} of the model holds (its metadata and its VRM); null without a VRM. */
    String exportFingerprint(Model model) throws Exception;

    /** The model's last {@code .joim}, null when it has none. */
    File exportFile(Model model) throws Exception;

    /**
     * Makes the written {@code .joim} the model's: a resource of the current user linked to the model, in place of the
     * one before (deleted).
     *
     * @param joim        a file in the {@link #uploadFolder}
     * @param fingerprint the {@link #exportFingerprint} it was written for
     * @param hash        the SHA-256 of the file (hex), known from writing it
     * @return the saved model
     */
    Model linkExport(Model model, File joim, String fingerprint, String hash) throws Exception;

    /**
     * Makes an imported {@code .joim} the model's: its VRM the converted file (no conversion), the {@code .joim} its
     * export (current), and no upload (the one before is deleted). What the metadata says is already on the model.
     *
     * @param joim     the uploaded {@code .joim}, in the {@link #uploadFolder}
     * @param fileName the name of the user's file
     * @param joimHash the SHA-256 of the {@code .joim} (hex), known from reading it
     * @param vrm      its VRM, written into the {@link #uploadFolder}
     * @param vrmHash  the SHA-256 of the VRM (hex), checked when it was read
     * @return the saved model
     */
    Model attachImport(Model model, File joim, String fileName, String joimHash, File vrm, String vrmHash) throws Exception;

    /**
     * The files of a model it no longer needs: the upload once it has a converted VRM (only a new conversion reads
     * it), and the files of older versions (VRMs, {@code .joim}s, snapshots, uploads it replaced) still on disk.
     *
     * @param uploadName  the name of the upload that can go, null when it stays
     * @param uploadBytes its size
     * @param oldFiles    the files of older versions
     * @param oldBytes    their size
     */
    record Cleanup(String uploadName, long uploadBytes, int oldFiles, long oldBytes) {

        public boolean isEmpty() {
            return uploadName == null && oldFiles == 0;
        }

        public long bytes() {
            return uploadBytes + oldBytes;
        }
    }

    /**
     * Drops a file the server made and has replaced (a model's {@code .joim}, a body's {@code .joia}): the resource is
     * deleted and so is its file, at once, unless another resource uses it. It is rebuilt from what it holds when it is
     * needed again, so it is not kept in the trash (it would be 60 MB or more for each save).
     *
     * @param resourceId the replaced resource, null or one that is gone is skipped
     */
    void discardDerived(Long resourceId) throws Exception;

    /** What {@link #cleanUp} would delete. */
    Cleanup cleanup(Model model) throws Exception;

    /**
     * Deletes the files the model no longer needs ({@link #cleanup}) for good: the upload is no longer the model's
     * ({@link Model#getUploadRemoved()}, a new upload brings it back), and the older versions can't be restored. A file
     * another resource still uses stays.
     *
     * @return the saved model
     */
    Model cleanUp(Model model) throws Exception;
}
