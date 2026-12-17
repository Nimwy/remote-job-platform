package com.remotejobplatform.jobservice.mapper;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.dto.CategoryResponse;
import com.remotejobplatform.jobservice.dto.ContactInfo;
import com.remotejobplatform.jobservice.dto.JobDetailResponse;
import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.entity.HrProfileContact;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.service.SlugService;

@Component
public class JobMapper {

    private final SlugService slugService;

    public JobMapper(SlugService slugService) {
        this.slugService = slugService;
    }

    public JobListItemResponse toListItem(Job job) {
        List<Tag> sortedTags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .sorted(Comparator.comparing(Tag::getId))
                .toList();

        String companyName = job.getHrProfile().getCompanyName();
        return new JobListItemResponse(
                job.getId(),
                job.getTitle(),
                job.getSlug(),
                companyName,
                slugService.slugify(companyName),
                new CategoryResponse(
                        job.getCategory().getId(),
                        job.getCategory().getName(),
                        job.getCategory().getSlug()
                ),
                job.getJobType().getValue(),
                job.getLocation(),
                job.getTimezone(),
                job.getSalaryMin(),
                job.getSalaryMax(),
                job.getCurrency(),
                sortedTags.stream().map(Tag::getName).toList(),
                sortedTags.stream().map(Tag::getSlug).toList(),
                job.getCreatedAt()
        );
    }

    public JobDetailResponse toDetail(Job job) {
        JobListItemResponse item = toListItem(job);

        List<ContactInfo> contacts = job.getHrProfile().getContacts().stream()
                .sorted(Comparator.comparing(HrProfileContact::getId))
                .map(contact -> new ContactInfo(contact.getChannel(), contact.getValue()))
                .toList();

        return new JobDetailResponse(
                item.id(),
                item.title(),
                item.slug(),
                item.companyName(),
                item.companySlug(),
                item.category(),
                item.jobType(),
                item.location(),
                item.timezone(),
                item.salaryMin(),
                item.salaryMax(),
                item.currency(),
                item.tags(),
                item.tagSlugs(),
                item.createdAt(),
                job.getDescription(),
                job.getRequirements(),
                job.getViews(),
                job.getExpiresAt(),
                contacts
        );
    }
}
