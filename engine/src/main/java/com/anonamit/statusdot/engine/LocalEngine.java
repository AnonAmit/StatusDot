package com.anonamit.statusdot.engine;

import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.Content;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;

import java.util.Collections;

/** Expose only Java types to the host. No previous conversation goes into a new turn. */
public final class LocalEngine implements AutoCloseable {
    private final Engine engine;

    public LocalEngine(String modelPath, String cachePath) {
        engine = new Engine(new EngineConfig(modelPath, new Backend.CPU(2), null, null, 1024, null, cachePath));
        engine.initialize();
    }

    public String generate(String policy, String task) {
        ConversationConfig config = new ConversationConfig(Contents.Companion.of(policy));
        try (Conversation chat = engine.createConversation(config)) {
            StringBuilder answer = new StringBuilder();
            for (Content part : chat.sendMessage(task, Collections.emptyMap()).getContents().getContents()) {
                if (part instanceof Content.Text) answer.append(((Content.Text) part).getText());
            }
            return answer.toString();
        }
    }

    @Override public void close() { engine.close(); }
}
