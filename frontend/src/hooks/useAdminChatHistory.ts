"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import * as chatHistoryService from "../services/chatHistory";

export function useAdminChatConversations(
  params: Parameters<typeof chatHistoryService.listChatConversations>[0] = {},
) {
  return useQuery({
    queryKey: ["admin-chat-conversations", params],
    queryFn: () => chatHistoryService.listChatConversations(params),
  });
}

export function useAdminChatConversation(id: string | null) {
  return useQuery({
    queryKey: ["admin-chat-conversation", id],
    queryFn: () => chatHistoryService.getChatConversation(id ?? ""),
    enabled: Boolean(id),
  });
}

export function useAdminDeleteChatConversation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: chatHistoryService.deleteChatConversation,
    onSuccess: (_data, id) => {
      queryClient.removeQueries({ queryKey: ["admin-chat-conversation", id] });
      queryClient.invalidateQueries({ queryKey: ["admin-chat-conversations"] });
    },
  });
}
