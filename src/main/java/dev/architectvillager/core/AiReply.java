package dev.architectvillager.core;

import com.google.gson.JsonObject;

/** blueprint is null for ordinary conversation. */
public record AiReply(String reply, JsonObject blueprint) {}
