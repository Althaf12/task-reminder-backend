package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.ListDto.InviteView;
import com.eternivity.taskreminder.dto.ListDto.ListView;
import com.eternivity.taskreminder.dto.ListDto.MemberView;
import com.eternivity.taskreminder.exception.BadRequestException;
import com.eternivity.taskreminder.exception.ForbiddenException;
import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskList;
import com.eternivity.taskreminder.model.TaskListMember;
import com.eternivity.taskreminder.repository.TaskListMemberRepository;
import com.eternivity.taskreminder.repository.TaskListRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.security.Secrets;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Shared lists. People join with an invite link the owner makes and passes on however they like; the link
 * works for seven days, until a new one is made, or until the owner turns it off. Only the owner renames or
 * deletes the list and removes members; any member can leave.
 */
@Service
public class ListService {

    static final Duration INVITE_LIFETIME = Duration.ofDays(7);
    static final int MAX_OWNED_LISTS = 20;
    static final int MAX_MEMBERS = 20;

    private final TaskListRepository lists;
    private final TaskListMemberRepository members;
    private final TaskRepository tasks;
    private final UserService userService;
    private final ApplicationEventPublisher events;

    public ListService(TaskListRepository lists, TaskListMemberRepository members, TaskRepository tasks,
                       UserService userService, ApplicationEventPublisher events) {
        this.lists = lists;
        this.members = members;
        this.tasks = tasks;
        this.userService = userService;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<ListView> lists(String userId) {
        List<TaskList> mine = lists.findForMember(userId);
        Map<UUID, List<TaskListMember>> byList = members.findByListIdInOrderByJoinedAt(
                        mine.stream().map(TaskList::getId).toList()).stream()
                .collect(Collectors.groupingBy(TaskListMember::getListId));
        Set<String> people = byList.values().stream().flatMap(List::stream).map(TaskListMember::getUserId)
                .collect(Collectors.toSet());
        Map<String, String> names = userService.displayNames(people);
        return mine.stream().map(l -> view(l, byList.getOrDefault(l.getId(), List.of()), names, userId)).toList();
    }

    @Transactional
    public ListView create(String userId, String name) {
        userService.ensureExists(userId);
        if (lists.countByOwnerId(userId) >= MAX_OWNED_LISTS) {
            throw new BadRequestException("You can have " + MAX_OWNED_LISTS + " shared lists");
        }
        TaskList list = new TaskList();
        list.setName(tidy(name));
        list.setOwnerId(userId);
        list = lists.save(list);
        members.save(new TaskListMember(list.getId(), userId));
        return viewOf(list, userId);
    }

    @Transactional
    public ListView rename(String userId, UUID id, String name) {
        TaskList list = owned(userId, id);
        list.setName(tidy(name));
        return viewOf(lists.save(list), userId);
    }

    /** Deletes the list. Each of its tasks becomes a private task of whoever holds it: its assignee, else its creator. */
    @Transactional
    public void delete(String userId, UUID id) {
        TaskList list = owned(userId, id);
        Set<String> affected = memberIds(id);
        for (Task t : tasks.findByListId(id)) {
            if (t.getAssigneeId() != null) t.setUserId(t.getAssigneeId());
            t.setAssigneeId(null);
            t.setListId(null);
            // Waiting on another task of the list no longer fits a private task
            t.getDependsOn().clear();
            t.getReminders().forEach(r -> r.setUserId(t.responsibleUserId()));
        }
        tasks.flush();
        lists.delete(list);
        events.publishEvent(new TasksChangedEvent(affected));
    }

    /** A new invite link; the previous one stops working. */
    @Transactional
    public InviteView invite(String userId, UUID id) {
        TaskList list = owned(userId, id);
        String token = Secrets.randomToken();
        list.setInviteHash(Secrets.sha256(token));
        list.setInviteExpiresAt(Instant.now().plus(INVITE_LIFETIME));
        lists.save(list);
        return new InviteView(token, list.getInviteExpiresAt());
    }

    @Transactional
    public void stopInvite(String userId, UUID id) {
        TaskList list = owned(userId, id);
        list.setInviteHash(null);
        list.setInviteExpiresAt(null);
        lists.save(list);
    }

    @Transactional
    public ListView join(String userId, String token) {
        TaskList list = lists.findByInviteHash(Secrets.sha256(token.trim()))
                .filter(l -> l.getInviteExpiresAt() != null && l.getInviteExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> new ResourceNotFoundException("This invite link has expired or was replaced"));
        userService.ensureExists(userId);
        if (!members.existsByListIdAndUserId(list.getId(), userId)) {
            if (members.countByListId(list.getId()) >= MAX_MEMBERS) {
                throw new BadRequestException("This list already has " + MAX_MEMBERS + " members");
            }
            members.save(new TaskListMember(list.getId(), userId));
        }
        return viewOf(list, userId);
    }

    /**
     * Removes a member, or lets a member leave. The tasks they created on the list pass to the owner, and the
     * tasks given to them go back to nobody, so nothing on the list belongs to someone who cannot see it.
     */
    @Transactional
    public void removeMember(String userId, UUID id, String memberId) {
        TaskList list = lists.findForMember(id, userId).orElseThrow(() -> new ResourceNotFoundException("List not found"));
        boolean owner = list.getOwnerId().equals(userId);
        if (!memberId.equals(userId) && !owner) throw new ForbiddenException("Only the list's owner can remove people");
        if (memberId.equals(list.getOwnerId())) throw new BadRequestException("The owner deletes the list instead of leaving it");
        TaskListMember member = members.findById(new TaskListMember.Key(id, memberId))
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        for (Task t : tasks.findByListId(id)) {
            boolean touched = false;
            if (memberId.equals(t.getUserId())) {
                t.setUserId(list.getOwnerId());
                touched = true;
            }
            if (memberId.equals(t.getAssigneeId())) {
                t.setAssigneeId(null);
                touched = true;
            }
            if (touched) t.getReminders().forEach(r -> r.setUserId(t.responsibleUserId()));
        }
        members.delete(member);
        events.publishEvent(new TasksChangedEvent(Set.of(memberId, list.getOwnerId())));
    }

    private TaskList owned(String userId, UUID id) {
        TaskList list = lists.findForMember(id, userId).orElseThrow(() -> new ResourceNotFoundException("List not found"));
        if (!list.getOwnerId().equals(userId)) throw new ForbiddenException("Only the list's owner can do that");
        return list;
    }

    private Set<String> memberIds(UUID listId) {
        return members.findByListId(listId).stream().map(TaskListMember::getUserId).collect(Collectors.toCollection(HashSet::new));
    }

    private ListView viewOf(TaskList list, String userId) {
        List<TaskListMember> people = members.findByListId(list.getId()).stream()
                .sorted(Comparator.comparing(TaskListMember::getJoinedAt)).toList();
        Map<String, String> names = userService.displayNames(people.stream().map(TaskListMember::getUserId).toList());
        return view(list, people, names, userId);
    }

    private static ListView view(TaskList l, List<TaskListMember> people, Map<String, String> names, String userId) {
        boolean inviteActive = l.getInviteHash() != null && l.getInviteExpiresAt() != null
                && l.getInviteExpiresAt().isAfter(Instant.now());
        boolean owner = l.getOwnerId().equals(userId);
        return new ListView(l.getId(), l.getName(), l.getOwnerId(), owner ? "OWNER" : "MEMBER",
                people.stream().map(m -> new MemberView(m.getUserId(), names.get(m.getUserId()),
                        m.getUserId().equals(l.getOwnerId()))).toList(),
                owner && inviteActive, owner && inviteActive ? l.getInviteExpiresAt() : null);
    }

    private static String tidy(String name) {
        String tidy = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (tidy.isEmpty()) throw new BadRequestException("Give the list a name");
        return tidy;
    }
}
