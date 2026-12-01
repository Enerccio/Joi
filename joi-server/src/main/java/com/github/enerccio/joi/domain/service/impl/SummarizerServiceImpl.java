package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.chat.WebResults;
import com.github.enerccio.joi.domain.chat.PrivacyNotes;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.joi.domain.chat.ToolUsage;
import com.github.enerccio.joi.domain.chat.JoiInference;
import com.github.enerccio.llm.commons.domain.service.InferenceSession;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.joi.domain.events.JoiEvents;
import com.github.enerccio.joi.domain.memory.SummaryCoverage;
import com.github.enerccio.joi.domain.jobs.JoiJobs;
import com.github.enerccio.llm.commons.domain.service.job.JobCallType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.service.SummarizerService;
import com.github.enerccio.joi.domain.service.SummaryService;
import com.github.enerccio.joi.domain.service.SummaryService.Lane;
import com.github.enerccio.joi.domain.summary.MessageTokens;
import com.github.enerccio.joi.domain.summary.ModelRound;
import com.github.enerccio.joi.domain.summary.SummaryDays;
import com.github.enerccio.joi.domain.summary.SummaryDays.Span;
import com.github.enerccio.joi.domain.summary.SummaryPlan;
import com.github.enerccio.joi.domain.summary.SummaryPlan.Cover;
import com.github.enerccio.joi.domain.summary.SummaryPlan.Kind;
import com.github.enerccio.joi.domain.summary.SummaryPlan.Settings;
import com.github.enerccio.joi.domain.summary.SummaryPlan.Unit;
import com.github.enerccio.joi.domain.summary.SummaryQueue;
import com.github.enerccio.joi.domain.summary.SummaryText;
import com.github.enerccio.joi.domain.templates.DaySummaryTemplateData;
import com.github.enerccio.joi.domain.templates.PeriodSummaryTemplateData;
import com.github.enerccio.joi.domain.templates.SummaryEventTemplateData;
import com.github.enerccio.joi.domain.templates.SummaryTemplateData;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.InferenceService;
import com.github.enerccio.llm.commons.domain.service.InferenceServices;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link SummarizerService}: the minute tick that looks at every assistant, the queue ({@link SummaryQueue}) and the work of
 * a job. What is due is decided by the pure {@link SummaryPlan}; this class reads the state for it, runs the jobs and writes
 * the summaries.
 */
public class SummarizerServiceImpl implements SummarizerService, InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(SummarizerServiceImpl.class);

    /** How often the assistants are looked at, in seconds; 0 for never (the tests ask for a look themselves). */
    public static final String TICK_PROPERTY = "joi.summary.tick-seconds";
    static final long TICK_SECONDS = 60;

    /** The kind of the stored messages that only answer a summary she was told about: they never make a summary themselves. */
    static final String NOISE = "node." + NodeServiceImpl.SUMMARY_CREATED;

    private static final Date EPOCH = new Date(0);
    private static final Date FAR = new Date(Long.MAX_VALUE / 4);
    /** What a model that does not say how long its context is is given of a conversation at once, in tokens. */
    private static final int DEFAULT_CHUNK_TOKENS = 24000;
    /** How many times the parts of a roll-up too long for its model are put together before it is sent as it is. */
    private static final int MAX_ROLL_DEPTH = 4;

    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private SummaryService summaryService;
    @Autowired
    private JoiTaskService joiTaskService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private PersonaService personaService;
    @Autowired
    private AIService aiService;
    @Autowired
    private InferenceServices inferenceServices;
    @Autowired
    private NodeService nodeService;
    @Autowired
    private QueuedEventService queuedEventService;
    @Autowired
    private UserService userService;
    @Autowired
    private User currentUser;
    @Autowired
    private PrivacyService privacyService;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final SummaryQueue queue = new SummaryQueue(executor);
    private final Map<Long, List<Runnable>> watchers = new ConcurrentHashMap<>();
    /** Per assistant: a job of the queue and a summary her turn makes never write side by side. */
    private final Map<Long, ReentrantLock> locks = new ConcurrentHashMap<>();
    private ScheduledExecutorService ticks;
    private Registration observer;

    @Override
    public void afterPropertiesSet() {
        queue.onChange(this::changed);
        long seconds = Long.getLong(TICK_PROPERTY, TICK_SECONDS);
        if (seconds <= 0) {
            return;
        }
        ticks = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "Joi summaries");
            thread.setDaemon(true);
            return thread;
        });
        ticks.scheduleWithFixedDelay(this::tick, seconds, seconds, TimeUnit.SECONDS);
        // a conversation that grows is looked at after every turn, not only once a minute
        observer = chatService.addEventObserver(TurnEvents.AFTER_CLEANUP, observation -> {
            try {
                Joi joi = observation.getJoi();
                if (joi != null) {
                    User owner = userService.find(currentUser.getId());
                    Long id = joi.getId();
                    executor.execute(() -> inScope(owner, () -> {
                        try {
                            check(joiService.find(id));
                        } catch (Exception e) {
                            log.warn("The summaries of the assistant were not looked at: {}", e.getMessage());
                        }
                    }));
                }
            } catch (Exception e) {
                log.warn("The summaries of the assistant were not looked at: {}", e.getMessage());
            }
        });
    }

    @Override
    public void destroy() {
        if (observer != null) {
            observer.unregister();
        }
        if (ticks != null) {
            ticks.shutdownNow();
        }
        executor.shutdownNow();
    }

    // ----------------------------------------------------------------------------------------------------------------
    // what the user and the nodes see
    // ----------------------------------------------------------------------------------------------------------------

    @Override
    public List<JobInfo> jobs(Joi joi) {
        List<JobInfo> list = new ArrayList<>();
        queue.running(joi.getId()).forEach(job -> list.add(info(job, true)));
        queue.pending(joi.getId()).forEach(job -> list.add(info(job, false)));
        return list;
    }

    private static JobInfo info(SummaryQueue.Job job, boolean running) {
        SummaryPlan.Job plan = ((Queued) job).job;
        return new JobInfo(plan.kind(), plan.from() == null ? null : Date.from(plan.from()), plan.to() == null ? null : Date.from(plan.to()), running);
    }

    @Override
    public Date coveredUpTo(Joi joi) throws Exception {
        Instant upTo = SummaryPlan.coveredUpTo(covers(summaryService.findAllOf(joi)));
        return upTo == Instant.MIN ? EPOCH : Date.from(upTo);
    }

    @Override
    public String prompt(Joi joi, boolean full) throws Exception {
        SummaryText text = new SummaryText(days(joi, personaService.getUserSetting()));
        List<SummaryText.Entry> entries = summaryService.findForPrompt(joi, EPOCH, FAR).stream()
                .filter(s -> s.getSummaryType() != SummaryType.ROLLING || StringUtils.isNotBlank(s.text(full)))
                .map(s -> new SummaryText.Entry(s.getSummaryType(), s.isPartial(), s.getCoverFrom().toInstant(), s.getCoverTo().toInstant(), s.text(full)))
                .toList();
        String list = text.list(entries);
        return list.isEmpty() ? null : list;
    }

    @Override
    public String period(Joi joi, Summary summary) throws Exception {
        return new SummaryText(days(joi, personaService.getUserSetting())).period(summary.getSummaryType(), summary.isPartial(),
                summary.getCoverFrom().toInstant(), summary.getCoverTo().toInstant());
    }

    @Override
    public List<ChatMessage> rangeUpTo(Joi joi, ChatMessage last) throws Exception {
        requireOwn(joi);
        return chatMessageService.findBetween(joi, coveredUpTo(joi), new Date(last.getSentAt().getTime() + 1));
    }

    @Override
    public void summarize(Joi joi, ChatMessage last) throws Exception {
        requireOwn(joi);
        if (rangeUpTo(joi, last).isEmpty()) {
            throw new IllegalArgumentException("There is nothing to summarize: the message is summarized already");
        }
        AI ai = summaryModel(joi);
        if (ai == null) {
            throw new IllegalStateException("There is no model to write the summary: choose a summary, auxiliary, deep reasoning or chat model");
        }
        submit(joi, ai, new SummaryPlan.Job(Kind.MANUAL, null, last.getSentAt().toInstant()));
    }

    @Override
    public Registration watch(Joi joi, Runnable onChange) throws Exception {
        requireOwn(joi);
        List<Runnable> list = watchers.computeIfAbsent(joi.getId(), id -> new CopyOnWriteArrayList<>());
        list.add(onChange);
        return () -> list.remove(onChange);
    }

    private void changed(long joiId) {
        List<Runnable> list = watchers.get(joiId);
        if (list != null) {
            for (Runnable watcher : list) {
                try {
                    watcher.run();
                } catch (RuntimeException e) {
                    log.warn("A watcher of the summaries failed: {}", e.getMessage());
                }
            }
        }
    }

    private void requireOwn(Joi joi) throws Exception {
        Joi stored = joi == null || joi.getId() == null ? null : joiService.find(joi.getId());
        if (stored == null || stored.isDeleted() || stored.getOwner() == null || !stored.getOwner().getId().equals(currentUser.getId())) {
            throw new SecurityException("Not an assistant of the user");
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // looking at the assistants
    // ----------------------------------------------------------------------------------------------------------------

    private void tick() {
        try {
            Map<Long, List<Long>> byOwner = new LinkedHashMap<>();
            for (Joi joi : joiService.findAll()) {
                if (!joi.isDeleted() && joi.getOwner() != null) {
                    byOwner.computeIfAbsent(joi.getOwner().getId(), id -> new ArrayList<>()).add(joi.getId());
                }
            }
            for (Map.Entry<Long, List<Long>> entry : byOwner.entrySet()) {
                User owner = userService.find(entry.getKey());
                if (owner == null) {
                    continue;
                }
                inScope(owner, () -> {
                    for (Long id : entry.getValue()) {
                        try {
                            check(joiService.find(id));
                        } catch (Exception e) {
                            log.warn("The summaries of the assistant {} were not looked at: {}", id, e.getMessage(), e);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            log.warn("The summaries were not looked at: {}", t.getMessage(), t);
        }
    }

    /** The name of the job in the log: whose summary and which. */
    private String label(Long joiId, SummaryPlan.Job job) {
        try {
            return joiService.name(joiService.find(joiId)) + " · " + job.kind().name().toLowerCase();
        } catch (Exception e) {
            return job.kind().name().toLowerCase();
        }
    }

    private void inScope(User owner, Runnable work) {
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            work.run();
        } catch (Throwable t) {
            log.error("A summary job could not run", t);
        }
    }

    @Override
    public void check(Joi joi) {
        try {
            Joi stored = joi == null || joi.getId() == null ? null : joiService.find(joi.getId());
            if (stored == null || stored.isDeleted()) {
                return;
            }
            AI ai = summaryModel(stored);
            if (ai == null) {
                return;
            }
            Config config = config(stored);
            State state = state(stored, config);
            List<SummaryPlan.Job> due = SummaryPlan.plan(AppClock.now().toInstant(), config.settings(), config.days(), state.covers(),
                    state.units(), waiting(stored));
            for (SummaryPlan.Job job : due) {
                submit(stored, ai, job);
            }
        } catch (Exception e) {
            log.warn("The summaries of the assistant were not looked at: {}", e.getMessage(), e);
        }
    }

    @Override
    public CompletableFuture<Void> settle(Joi joi) {
        CompletableFuture<Void> settled = new CompletableFuture<>();
        if (joi == null || joi.getId() == null) {
            settled.complete(null);
            return settled;
        }
        Long id = joi.getId();
        check(joi);
        List<Runnable> list = watchers.computeIfAbsent(id, key -> new CopyOnWriteArrayList<>());
        Runnable[] watcher = new Runnable[1];
        watcher[0] = () -> {
            if (queue.pending(id).isEmpty() && queue.running(id).isEmpty()) {
                list.remove(watcher[0]);
                settled.complete(null);
            }
        };
        list.add(watcher[0]);
        // done already (nothing was due), or it ended before the watcher was there
        watcher[0].run();
        return settled;
    }

    private void submit(Joi joi, AI ai, SummaryPlan.Job job) throws Exception {
        Lane lane = summaryService.lane(ai);
        queue.submit(lane.key(), lane.limit(), new Queued(joi.getId(), currentUser.getId(), job));
    }

    /** A job in the queue: it runs in the request scope of the assistant's user. */
    private final class Queued implements SummaryQueue.Job {
        private final Long joiId;
        private final Long ownerId;
        private final SummaryPlan.Job job;

        Queued(Long joiId, Long ownerId, SummaryPlan.Job job) {
            this.joiId = joiId;
            this.ownerId = ownerId;
            this.job = job;
        }

        @Override
        public Long joiId() {
            return joiId;
        }

        @Override
        public int rank() {
            return job.kind().rank();
        }

        @Override
        public int priority() {
            return job.kind().priority();
        }

        @Override
        public String key() {
            return job.key();
        }

        @Override
        public void run() throws Exception {
            User owner = userService.find(ownerId);
            if (owner == null) {
                return;
            }
            try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
                 InRequestScope _ = new InRequestScope(attributes)) {
                JoiJobs.run(JoiJobs.SUMMARY, label(joiId, job), JobCallType.LLM, () -> execute(joiId, job));
            }
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the state and the settings
    // ----------------------------------------------------------------------------------------------------------------

    /** The settings along the chain (hers, the user's, the default) and the days they make. */
    private record Config(Settings settings, SummaryDays days, SummaryText text) {
    }

    /** What the rules look at: her summaries and the messages none of them covers. */
    private record State(List<Summary> summaries, List<Cover> covers, List<ChatMessage> messages, List<Unit> units) {
    }

    private Config config(Joi joi) throws Exception {
        JoiUserSetting setting = personaService.getUserSetting();
        int quiet = first(joi.getPauseMinutes(), setting.getPauseMinutes(), JoiDefaults.PAUSE_MINUTES);
        boolean auto = first(joi.getAutoSummary(), setting.getAutoSummary(), false);
        int percent = first(joi.getAutoSummaryPercent(), setting.getAutoSummaryPercent(), JoiDefaults.AUTO_SUMMARY_PERCENT);
        int forced = historyPercent(joi, setting);
        // her history is every message no summary covers, with no count: when it would run out of her chat model's context, the
        // oldest are summarized, whether she summarizes on her own when it grows or not (then only at the context); in privacy mode
        // her turns run on her private chat model, whose context may be much shorter than her chat model's
        AI chat = privacyService.turnModel(joi);
        if (chat == null) {
            chat = chatService.chatModel(joi);
        }
        int context = historyContext(chat, forced);
        int tokens = JoiDefaults.AUTO_SUMMARY_TOKENS;
        if (context > 0) {
            // her own share of the context, never past the share where the history is summarized anyway
            int own = (int) ((long) chat.getMaxContext() * Math.max(1, percent) / 100);
            tokens = auto ? Math.min(own, context) : context;
            auto = true;
        }
        Settings settings = new Settings(quiet, auto, tokens,
                time(StringUtils.defaultIfBlank(joi.getWeeklySummaryTime(), setting.getWeeklySummaryTime()), JoiDefaults.SUMMARY_TIME),
                time(StringUtils.defaultIfBlank(joi.getMonthlySummaryTime(), setting.getMonthlySummaryTime()), JoiDefaults.SUMMARY_TIME),
                time(StringUtils.defaultIfBlank(joi.getYearlySummaryTime(), setting.getYearlySummaryTime()), JoiDefaults.SUMMARY_TIME));
        SummaryDays days = days(joi, setting);
        return new Config(settings, days, new SummaryText(days));
    }

    /**
     * The tokens of the context of her chat model her history may take before its oldest messages are summarized ({@code percent} of
     * it; the rest is her system prompt and her reply), 0 when the model does not say how long its context is.
     */
    public static int historyContext(AI chat, int percent) {
        if (chat == null || chat.getMaxContext() == null || chat.getMaxContext() <= 0) {
            return 0;
        }
        return (int) ((long) chat.getMaxContext() * percent / 100);
    }

    /**
     * The share of her chat model's context (percent) past which her history is always summarized: hers, the user's, the default
     * ({@link JoiDefaults#HISTORY_SUMMARY_PERCENT}), held between 1 and {@link JoiDefaults#HISTORY_SUMMARY_MAX_PERCENT}.
     */
    public static int historyPercent(Joi joi, JoiUserSetting setting) {
        int percent = first(joi.getHistorySummaryPercent(), setting.getHistorySummaryPercent(), JoiDefaults.HISTORY_SUMMARY_PERCENT);
        return Math.clamp(percent, 1, JoiDefaults.HISTORY_SUMMARY_MAX_PERCENT);
    }

    /** Her day: it begins at her day boundary (hers, the user's, the default) in the server's zone. */
    private static SummaryDays days(Joi joi, JoiUserSetting setting) {
        LocalTime boundary = time(StringUtils.defaultIfBlank(joi.getDayBoundary(), setting.getDayBoundary()), JoiDefaults.DAY_BOUNDARY);
        return new SummaryDays(boundary, AppClock.INSTANCE.getZone());
    }

    private static <T> T first(T own, T ofUser, T fallback) {
        return own != null ? own : ofUser != null ? ofUser : fallback;
    }

    private static LocalTime time(String text, String fallback) {
        try {
            return LocalTime.parse(StringUtils.defaultIfBlank(text, fallback).strip());
        } catch (DateTimeParseException e) {
            return LocalTime.parse(fallback);
        }
    }

    private State state(Joi joi, Config config) throws Exception {
        List<Summary> summaries = summaryService.findAllOf(joi);
        List<Cover> covers = covers(summaries);
        Instant upTo = SummaryPlan.coveredUpTo(covers);
        List<ChatMessage> messages = List.of();
        Date last = chatMessageService.findLastSentAt(List.of(joi)).get(joi.getId());
        // a conversation that is summarized to its end is not read again every minute
        if (last != null && (upTo == Instant.MIN || !last.toInstant().isBefore(upTo))) {
            messages = chatMessageService.findBetween(joi, upTo == Instant.MIN ? EPOCH : Date.from(upTo), FAR);
        }
        List<Unit> units = messages.stream().map(m -> new Unit(m.getSentAt().toInstant(), tokens(m), NOISE.equals(m.getEventKind()))).toList();
        return new State(summaries, covers, messages, units);
    }

    private static List<Cover> covers(List<Summary> summaries) {
        return summaries.stream().map(s -> new Cover(s.getSummaryType(), s.getCoverFrom().toInstant(), s.getCoverTo().toInstant(), s.isPartial())).toList();
    }

    /** About how many tokens the exchange takes in a prompt ({@link MessageTokens}). */
    static int tokens(ChatMessage message) {
        return MessageTokens.of(message);
    }

    private boolean waiting(Joi joi) throws Exception {
        return !joiTaskService.findByStatus(joi, EnumSet.of(JoiTaskStatus.QUEUED, JoiTaskStatus.RUNNING, JoiTaskStatus.WAITING)).isEmpty();
    }

    /** Her summary model: hers, the user's; else the small-jobs model, the heavy one, the chat model, each hers first. */
    private AI summaryModel(Joi joi) throws Exception {
        JoiUserSetting setting = personaService.getUserSetting();
        List<AI> ais = aiService.findAllForUser();
        for (Long id : new Long[]{joi.getSummaryModel(), setting.getSummaryModel(), joi.getAuxiliaryModel(), setting.getAuxiliaryModel(),
                joi.getReasoningModel(), setting.getReasoningModel()}) {
            AI ai = id == null ? null : ais.stream().filter(a -> id.equals(a.getId())).findFirst().orElse(null);
            if (ai != null) {
                return ai;
            }
        }
        return chatService.chatModel(joi);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // a job
    // ----------------------------------------------------------------------------------------------------------------

    private void execute(Long joiId, SummaryPlan.Job job) throws Exception {
        Joi joi = joiService.find(joiId);
        if (joi == null || joi.isDeleted()) {
            return;
        }
        awaitIdle(joi);
        // one at a time with a summary her turn makes (makeRoom): the jobs of the queue wait for her turn, that one runs in it
        ReentrantLock lock = lock(joiId);
        lock.lock();
        try {
            Made made = make(joi, job);
            if (made == null) {
                return;
            }
            for (Summary summary : made.summaries()) {
                tell(joi, made.config(), summary);
            }
        } finally {
            lock.unlock();
        }
        changed(joiId);
    }

    /** What a job wrote, with the settings it was written with. */
    private record Made(Config config, List<Summary> summaries) {
    }

    private ReentrantLock lock(Long joiId) {
        return locks.computeIfAbsent(joiId, id -> new ReentrantLock());
    }

    /** Writes the summaries of the job; null when it is not due any more. */
    private Made make(Joi joi, SummaryPlan.Job job) throws Exception {
        Config config = config(joi);
        State state = state(joi, config);
        if (job.kind() != Kind.MANUAL && job.kind() != Kind.CONTEXT) {
            // what was due when it was queued may not be now: the user wrote again, a task was started, it was summarized already
            boolean due = SummaryPlan.plan(AppClock.now().toInstant(), config.settings(), config.days(), state.covers(), state.units(),
                    waiting(joi)).stream().anyMatch(j -> j.key().equals(job.key()));
            if (!due) {
                return null;
            }
        }
        if (job.kind() == Kind.CONTEXT && state.messages().size() < 2) {
            // the newest message is never summarized: with one, there is nothing to make room with
            return new Made(config, List.of());
        }
        AI ai = summaryModel(joi);
        if (ai == null) {
            throw new IllegalStateException("There is no model to write the summary");
        }
        InferenceService service = inferenceServices.forAIOrThrow(ai);
        Work work = new Work(joi, ai, service, config, state);
        List<Summary> told;
        // its own cache key, so a summary does not take the cache of her conversation
        try (InferenceSession _ = JoiInference.open(JoiInference.SUMMARIZE, joi, ai)) {
            told = switch (job.kind()) {
                case DAY_ROLL -> work.rollDay(config.days().spanOf(SummaryType.DAY, job.from()));
                case QUIET -> work.summarizeOpen(null, false, "quiet");
                case AUTO, CONTEXT -> work.summarizeOpen(null, true, "auto");
                case MANUAL -> work.summarizeOpen(job.to(), false, "manual");
                case WEEK, MONTH, YEAR -> work.rollPeriod(job.kind(), new Span(job.kind().periodType(), job.from(), job.to()));
            };
        }
        return new Made(config, told);
    }

    @Override
    public CompletableFuture<List<String>> makeRoom(Joi joi) {
        CompletableFuture<List<String>> made = new CompletableFuture<>();
        Long joiId = joi == null ? null : joi.getId();
        User owner;
        try {
            owner = joiId == null ? null : userService.find(currentUser.getId());
        } catch (Exception e) {
            owner = null;
        }
        if (owner == null) {
            made.complete(List.of());
            return made;
        }
        User user = owner;
        SummaryPlan.Job job = new SummaryPlan.Job(Kind.CONTEXT, null, null);
        executor.execute(() -> {
            try (ApiRequestAttributes attributes = new ApiRequestAttributes(user, new SessionPoint());
                 InRequestScope _ = new InRequestScope(attributes)) {
                JoiJobs.run(JoiJobs.SUMMARY, label(joiId, job), JobCallType.LLM, () -> {
                    Joi stored = joiService.find(joiId);
                    if (stored == null || stored.isDeleted()) {
                        made.complete(List.of());
                        return;
                    }
                    // not through the queue: its jobs wait for her turn to end, and this one is in her turn
                    ReentrantLock lock = lock(joiId);
                    lock.lock();
                    try {
                        Made written = make(stored, job);
                        List<String> events = new ArrayList<>();
                        for (Summary summary : written == null ? List.<Summary>of() : written.summaries()) {
                            events.add(eventText(stored, written.config(), summary));
                        }
                        made.complete(events);
                    } finally {
                        lock.unlock();
                    }
                });
            } catch (Throwable t) {
                made.completeExceptionally(t);
            } finally {
                made.complete(List.of());
                changed(joiId);
            }
        });
        return made;
    }

    /** Waits for the reply that is going on (and what is queued behind it): a summary is made between her turns, not in one. */
    private void awaitIdle(Joi joi) throws Exception {
        CompletableFuture<Void> idle = new CompletableFuture<>();
        chatService.whenIdle(joi, () -> idle.complete(null));
        idle.get(10, TimeUnit.MINUTES);
    }

    /** The work of one job: the model it writes with and what it read. */
    private final class Work {
        private final Joi joi;
        private final AI ai;
        private final InferenceService service;
        private final Config config;
        private final State state;

        /** The private model that writes the full texts, looked up when a summary of private messages is made; null for none. */
        private AI privateAi;
        private boolean privateLooked;

        Work(Joi joi, AI ai, InferenceService service, Config config, State state) {
            this.joi = joi;
            this.ai = ai;
            this.service = service;
            this.config = config;
            this.state = state;
        }

        /** Asks the summary model: the public text. */
        private ModelRound.Result complete(String prompt) throws Exception {
            return ModelRound.complete(service, prompt, () -> false);
        }

        /** The private model that writes the full texts; null when the user has none. */
        private AI privateAi() throws Exception {
            if (!privateLooked) {
                privateLooked = true;
                privateAi = privacyService.privateModel(joi, ai);
            }
            return privateAi;
        }

        /** Asks the private model ({@link #privateAi}, which must be there). */
        private ModelRound.Result askPrivate(String prompt) throws Exception {
            AI reader = privateAi();
            if (reader.getId().equals(ai.getId())) {
                return complete(prompt);
            }
            try (InferenceSession _ = JoiInference.open(JoiInference.SUMMARIZE, joi, reader)) {
                return ModelRound.complete(inferenceServices.forAIOrThrow(reader), prompt, () -> false);
            }
        }

        /** Whether there is a private model for the full texts; says in the log that there is none. */
        private boolean canWritePrivate() throws Exception {
            if (privateAi() != null) {
                return true;
            }
            log.warn("A summary of {} has private messages and there is no private model to write its full text: it has the public text only",
                    joi.getUuid());
            return false;
        }

        /**
         * Asks a private model for the full text (of private messages, or of summaries with full texts); null when the user has no
         * private model: the summary then has its public text only, and what was private is not in any summary.
         */
        private Full completePrivate(String prompt) throws Exception {
            return canWritePrivate() ? new Full(askPrivate(prompt).text(), privateAi().getName()) : null;
        }

        // ------------------------------------------------------------------------------------ from the messages

        /**
         * Summarizes the messages no summary covers (the ones up to {@code limit}, or the oldest of them when the
         * conversation grew): a summary of each day they were sent in, and of each part of a day too long for the model.
         */
        List<Summary> summarizeOpen(Instant limit, boolean oldest, String origin) throws Exception {
            List<ChatMessage> open = new ArrayList<>(state.messages());
            if (limit != null) {
                open.removeIf(m -> m.getSentAt().toInstant().isAfter(limit));
            }
            if (oldest) {
                open = oldest(open);
            }
            return summarize(open, origin, limit != null);
        }

        /** The oldest messages that leave her about half of what she may keep, never the newest one. */
        private List<ChatMessage> oldest(List<ChatMessage> open) {
            if (open.isEmpty()) {
                return open;
            }
            int keep = Math.max(1, config.settings().autoTokens() / 2);
            int start = open.size() - 1;
            long sum = tokens(open.get(start));
            while (start > 0 && sum + tokens(open.get(start - 1)) <= keep) {
                start--;
                sum += tokens(open.get(start));
            }
            return open.subList(0, start);
        }

        private List<Summary> summarize(List<ChatMessage> messages, String origin, boolean evenReactions) throws Exception {
            Map<Instant, List<ChatMessage>> byDay = new LinkedHashMap<>();
            for (ChatMessage message : messages) {
                byDay.computeIfAbsent(config.days().spanOf(SummaryType.DAY, message.getSentAt().toInstant()).from(), d -> new ArrayList<>()).add(message);
            }
            List<Summary> made = new ArrayList<>();
            for (List<ChatMessage> day : byDay.values()) {
                // the answers to summaries are not worth a summary of their own, unless the user asked for it
                if (!evenReactions && day.stream().allMatch(m -> NOISE.equals(m.getEventKind()))) {
                    continue;
                }
                for (List<ChatMessage> part : parts(day)) {
                    made.add(summarizeMessages(part, origin));
                }
            }
            return made;
        }

        /**
         * The messages of a day in parts the model can read at once: with private messages in the day, the private model reads the
         * whole part too, so a part fits the shorter of the two contexts.
         */
        private List<List<ChatMessage>> parts(List<ChatMessage> day) throws Exception {
            int budget = budget(ai);
            if (PrivacyNotes.anyPrivate(day) && privateAi() != null) {
                budget = Math.min(budget, budget(privateAi()));
            }
            List<List<ChatMessage>> parts = new ArrayList<>();
            List<ChatMessage> part = new ArrayList<>();
            long sum = 0;
            for (ChatMessage message : day) {
                int size = tokens(message);
                if (!part.isEmpty() && sum + size > budget) {
                    parts.add(part);
                    part = new ArrayList<>();
                    sum = 0;
                }
                part.add(message);
                sum += size;
            }
            if (!part.isEmpty()) {
                parts.add(part);
            }
            return parts;
        }

        private Summary summarizeMessages(List<ChatMessage> messages, String origin) throws Exception {
            Instant from = messages.getFirst().getSentAt().toInstant();
            Instant last = messages.getLast().getSentAt().toInstant();
            SummaryTemplateData data = new SummaryTemplateData();
            data.setSpan(config.text().span(from, last));
            data.setConversation(transcript(messages.stream().<PrivacyNotes.Piece>map(PrivacyNotes.Said::new).toList()));
            boolean secret = PrivacyNotes.anyPrivate(messages);
            Full full = null;
            ModelRound.Result result;
            if (secret) {
                // two passes: a private model reads it all, the summary model reads it with the private messages left out (notes in
                // their place); with nothing public left, the notes are the public text
                full = completePrivate(personaService.render(joi, JoiPromptField.SUMMARY_PROMPT, data));
                List<PrivacyNotes.Piece> view = PrivacyNotes.publicView(messages, joi.isPrivacyMode());
                String open = transcript(view);
                if (view.stream().noneMatch(piece -> piece instanceof PrivacyNotes.Said)) {
                    result = new ModelRound.Result(open, null, 0, 0);
                } else {
                    data.setConversation(open);
                    result = complete(personaService.render(joi, JoiPromptField.SUMMARY_PROMPT, data));
                }
            } else {
                result = complete(personaService.render(joi, JoiPromptField.SUMMARY_PROMPT, data));
            }
            Summary summary = new Summary();
            summary.setJoi(joi);
            summary.setSummaryType(SummaryType.DAY);
            summary.setCoverFrom(Date.from(from));
            summary.setCoverTo(Date.from(last.plusMillis(1)));
            summary.setPartial(true);
            summary.setOrigin(origin);
            summary.setMessageCount(messages.size());
            summary.setPrivateMode(secret);
            return keep(summary, result, full);
        }

        /** The conversation as the summary prompt reads it; a run of private messages left out is its notes. */
        private String transcript(List<PrivacyNotes.Piece> pieces) throws Exception {
            String character = joiService.name(joi);
            String user = StringUtils.defaultIfBlank(joi.getUserName(), personaService.userName());
            StringBuilder out = new StringBuilder();
            for (PrivacyNotes.Piece piece : pieces) {
                if (piece instanceof PrivacyNotes.Hidden hidden) {
                    out.append(PrivacyNotes.notes(personaService, joi, hidden)).append('\n');
                    continue;
                }
                ChatMessage message = ((PrivacyNotes.Said) piece).message();
                String when = config.text().moment(message.getSentAt().toInstant());
                if (StringUtils.isNotBlank(message.getInput()) || !message.imageUuids().isEmpty()) {
                    out.append('[').append(when).append("] ");
                    if (message.getType() == ChatMessageType.EVENT) {
                        out.append("(event").append(StringUtils.isBlank(message.getEventKind()) ? "" : " " + message.getEventKind()).append(") ");
                    } else {
                        out.append(user).append(": ");
                    }
                    out.append(WebResults.brief(StringUtils.defaultString(message.getInput())).strip());
                    // the image is not in a summary: what a model that sees wrote about it, else that there was one
                    List<String> notes = message.imageNoteTexts();
                    for (int i = 0; i < message.imageUuids().size(); i++) {
                        out.append(" [attached an image").append(i < notes.size() && StringUtils.isNotBlank(notes.get(i)) ? ": " + notes.get(i).strip() : "").append(']');
                    }
                    out.append('\n');
                }
                // what her tools brought that stays in her history (a part of a book she read): the summary carries it on
                for (ToolUsage usage : ToolUsage.fromJson(message.getToolCalls())) {
                    if (usage.kept()) {
                        out.append('(').append(character).append(" used ").append(usage.name())
                                .append(StringUtils.isBlank(usage.arguments()) || "{}".equals(usage.arguments().strip()) ? "" : " " + usage.arguments().strip())
                                .append(", which answered: ").append(WebResults.brief(StringUtils.defaultString(usage.result())).strip()).append(")\n");
                    }
                }
                if (StringUtils.isNotBlank(message.getResponse())) {
                    out.append(character).append(": ").append(message.getResponse().strip()).append('\n');
                }
            }
            return out.toString().strip();
        }

        // ------------------------------------------------------------------------------------ from summaries

        /**
         * A day that ended: what is left of it is summarized, and its parts become one day summary. One part alone only
         * takes the whole day for its time (no model is asked).
         */
        List<Summary> rollDay(Span day) throws Exception {
            List<ChatMessage> left = state.messages().stream().filter(m -> day.contains(m.getSentAt().toInstant(), m.getSentAt().toInstant())).toList();
            List<Summary> made = new ArrayList<>(summarize(left, "roll", false));
            // the parts are what the day has now, the ones just made too
            List<Summary> parts = summaryService.findAllOf(joi).stream().filter(s -> s.getSummaryType() == SummaryType.DAY && s.isPartial()
                    && day.contains(s.getCoverFrom().toInstant(), s.getCoverTo().toInstant())).toList();
            if (parts.isEmpty()) {
                return List.of();
            }
            if (parts.size() == 1) {
                Summary only = parts.getFirst();
                only.setCoverFrom(Date.from(day.from()));
                only.setCoverTo(Date.from(day.to()));
                only.setPartial(false);
                Summary whole = summaryService.save(only);
                // a part that was only just made is news to her; one she was told about already is not
                return made.isEmpty() ? List.of() : List.of(whole);
            }
            PeriodData data = new PeriodData(parts, day);
            String label = config.text().period(SummaryType.DAY, false, day.from(), day.to());
            RollPrompt prompt = (when, summaries) -> {
                DaySummaryTemplateData template = new DaySummaryTemplateData();
                template.setDay(when);
                template.setSummaries(summaries);
                return personaService.render(joi, JoiPromptField.DAY_SUMMARY_PROMPT, template);
            };
            boolean secret = data.secret();
            Full full = secret ? rollUpPrivate(data.entries(true), label, prompt) : null;
            ModelRound.Result result = rollUp(data.entries(false), label, budget(ai), prompt, this::complete, 0);
            Summary merged = new Summary();
            merged.setJoi(joi);
            merged.setSummaryType(SummaryType.DAY);
            merged.setCoverFrom(Date.from(day.from()));
            merged.setCoverTo(Date.from(day.to()));
            merged.setOrigin("roll");
            merged.setMessageCount(parts.stream().mapToInt(p -> p.getMessageCount() == null ? 0 : p.getMessageCount()).sum());
            merged.setPrivateMode(secret || parts.stream().anyMatch(Summary::isPrivateMode));
            Summary saved = keep(merged, result, full);
            for (Summary part : parts) {
                summaryService.delete(part, false);
            }
            return List.of(saved);
        }

        /** A week, a month or a year that ended: its summaries (the longest of each time, the shorter ones inside it are covered) in one. */
        List<Summary> rollPeriod(Kind kind, Span period) throws Exception {
            SummaryType type = kind.periodType();
            List<Summary> inside = summaryService.findAllOf(joi).stream().filter(s -> s.getSummaryType() != SummaryType.ROLLING
                    && s.getSummaryType().getRank() < type.getRank() && !s.isPartial()
                    && period.contains(s.getCoverFrom().toInstant(), s.getCoverTo().toInstant())).toList();
            List<Summary> sources = SummaryCoverage.uncovered(inside);
            if (sources.isEmpty()) {
                return List.of();
            }
            Summary summary = new Summary();
            summary.setJoi(joi);
            summary.setSummaryType(type);
            summary.setCoverFrom(Date.from(period.from()));
            summary.setCoverTo(Date.from(period.to()));
            summary.setOrigin("roll");
            summary.setPrivateMode(sources.stream().anyMatch(Summary::isPrivateMode));
            if (sources.size() == 1) {
                // nothing to put together: the one summary takes the whole time, both its texts
                Summary only = sources.getFirst();
                summary.setSummary(only.getSummary());
                summary.setModelUsed(only.getModelUsed());
                summary.setFullSummary(only.getFullSummary());
                summary.setFullModelUsed(only.getFullModelUsed());
                summaryService.save(summary);
                return List.of();
            }
            PeriodData sourceData = new PeriodData(sources, period);
            String label = config.text().period(type, false, period.from(), period.to());
            JoiPromptField field = switch (kind) {
                case WEEK -> JoiPromptField.WEEK_SUMMARY_PROMPT;
                case MONTH -> JoiPromptField.MONTH_SUMMARY_PROMPT;
                default -> JoiPromptField.YEAR_SUMMARY_PROMPT;
            };
            RollPrompt prompt = (when, summaries) -> {
                PeriodSummaryTemplateData data = new PeriodSummaryTemplateData();
                data.setPeriod(when);
                data.setSummaries(summaries);
                return personaService.render(joi, field, data);
            };
            // the full texts to a private model, the public ones to the summary model
            Full full = sourceData.secret() ? rollUpPrivate(sourceData.entries(true), label, prompt) : null;
            return List.of(keep(summary, rollUp(sourceData.entries(false), label, budget(ai), prompt, this::complete, 0), full));
        }

        /** The full text of a roll-up, by the private model; null when the user has none. */
        private Full rollUpPrivate(List<SummaryText.Entry> entries, String label, RollPrompt prompt) throws Exception {
            if (!canWritePrivate()) {
                return null;
            }
            return new Full(rollUp(entries, label, budget(privateAi()), prompt, this::askPrivate, 0).text(), privateAi().getName());
        }

        /**
         * A roll-up of summaries (oldest first) in one prompt when it fits the model ({@code budget}, in tokens); else in parts that each
         * fit, every part summarized with the same prompt for its own stretch of time, and then the parts the same way, until one prompt
         * holds them ({@link #MAX_ROLL_DEPTH} times at most, then it is sent as it is). A summary that fits only alone is shortened alone
         * when nothing else would make the prompt smaller.
         */
        private ModelRound.Result rollUp(List<SummaryText.Entry> entries, String label, int budget, RollPrompt prompt, Ask ask, int depth)
                throws Exception {
            List<SummaryText.Entry> texts = entries.stream().filter(e -> StringUtils.isNotBlank(e.text())).toList();
            String whole = prompt.render(label, config.text().list(texts));
            if (texts.size() < 2 || depth >= MAX_ROLL_DEPTH || MessageTokens.of(whole) <= budget) {
                return ask.ask(whole);
            }
            int room = Math.max(1, budget - MessageTokens.of(prompt.render(label, "")));
            List<List<SummaryText.Entry>> groups = new ArrayList<>();
            List<SummaryText.Entry> group = new ArrayList<>();
            long sum = 0;
            for (SummaryText.Entry entry : texts) {
                // the blank line between two of them is not worth counting
                int size = MessageTokens.of(config.text().list(List.of(entry)));
                if (!group.isEmpty() && sum + size > room) {
                    groups.add(group);
                    group = new ArrayList<>();
                    sum = 0;
                }
                group.add(entry);
                sum += size;
            }
            groups.add(group);
            if (groups.size() < 2) {
                return ask.ask(whole);
            }
            boolean shortenAlone = groups.size() == texts.size();
            List<SummaryText.Entry> next = new ArrayList<>();
            for (List<SummaryText.Entry> part : groups) {
                SummaryText.Entry first = part.getFirst();
                if (part.size() == 1 && !shortenAlone) {
                    next.add(first);
                    continue;
                }
                Instant from = first.from();
                Instant to = part.getLast().to();
                String text = ask.ask(prompt.render(config.text().stretch(from, to), config.text().list(part))).text();
                next.add(new SummaryText.Entry(first.type(), first.partial(), from, to, text, true));
            }
            return rollUp(next, label, budget, prompt, ask, depth + 1);
        }

        private Summary keep(Summary summary, ModelRound.Result result, Full full) throws Exception {
            if (full != null && StringUtils.isNotBlank(full.text())) {
                summary.setFullSummary(full.text());
                summary.setFullModelUsed(full.model());
            }
            summary.setSummary(result.text());
            summary.setReasoning(StringUtils.defaultIfBlank(result.reasoning(), null));
            summary.setSummaryTokens(result.completionTokens());
            summary.setModelUsed(ai.getName());
            return summaryService.save(summary);
        }
    }

    /** The full text of a summary and the private model that wrote it. */
    private record Full(String text, String model) {
    }

    /** What a model can read of a conversation or of summaries at once, in tokens: half of its context, the rest is the prompt and the answer. */
    private static int budget(AI ai) {
        return ai != null && ai.getMaxContext() != null && ai.getMaxContext() > 0 ? ai.getMaxContext() / 2 : DEFAULT_CHUNK_TOKENS;
    }

    /** The prompt of a roll-up: the time in words and the summaries in it. */
    @FunctionalInterface
    private interface RollPrompt {
        String render(String when, String summaries) throws Exception;
    }

    /** One of the models, asked. */
    @FunctionalInterface
    private interface Ask {
        ModelRound.Result ask(String prompt) throws Exception;
    }

    /** The summaries a longer one is made of, as the prompt reads them. */
    private record PeriodData(List<Summary> summaries, Span period) {

        /** The texts, oldest first: the full ones (for a private model) or the public ones. */
        List<SummaryText.Entry> entries(boolean full) {
            return summaries.stream().sorted(java.util.Comparator.comparing(Summary::getCoverFrom))
                    .map(s -> new SummaryText.Entry(s.getSummaryType(), s.isPartial(), s.getCoverFrom().toInstant(), s.getCoverTo().toInstant(), s.text(full)))
                    .toList();
        }

        /** Whether any of them has a full text: the longer one is written twice, its full text by a private model. */
        boolean secret() {
            return summaries.stream().anyMatch(s -> StringUtils.isNotBlank(s.getFullSummary()));
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // telling her
    // ----------------------------------------------------------------------------------------------------------------

    /** What she is told of the summary, from her template {@code SUMMARY_EVENT}. */
    private String eventText(Joi joi, Config config, Summary summary) throws Exception {
        SummaryEventTemplateData data = new SummaryEventTemplateData();
        data.setKind(SummaryText.name(summary.getSummaryType(), summary.isPartial()));
        data.setSpan(config.text().period(summary.getSummaryType(), summary.isPartial(), summary.getCoverFrom().toInstant(), summary.getCoverTo().toInstant()));
        // the public text: what she is told is stored as a message, and goes to whichever model she is on then
        data.setDigest(summary.getSummary());
        return personaService.render(joi, JoiPromptField.SUMMARY_EVENT, data).strip();
    }

    /** She is told what was summarized, in one event: through a node that is connected, else when one connects. */
    private void tell(Joi joi, Config config, Summary summary) {
        try {
            String text = eventText(joi, config, summary);
            if (!nodeService.tell(joi, text, NodeServiceImpl.SUMMARY_CREATED)) {
                JsonObject payload = new JsonObject();
                payload.addProperty("summary", summary.getUuid());
                payload.addProperty("type", summary.getSummaryType().name().toLowerCase());
                payload.addProperty("partial", summary.isPartial());
                QueuedEvent event = new QueuedEvent();
                event.setJoi(joi);
                event.setKind(JoiEvents.SUMMARY_CREATED);
                event.setOccurredAt(AppClock.now());
                event.setText(text);
                event.setPayload(payload.toString());
                queuedEventService.save(event);
            }
        } catch (Exception e) {
            log.warn("She was not told that the summary {} was made: {}", summary.getUuid(), e.getMessage(), e);
        }
    }
}
