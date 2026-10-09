package com.campusflow.service.mapper;

import com.campusflow.domain.User;
import com.campusflow.shared.UserPublicDTO;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface UserPublicMapper {
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "id", source = "id")
    @Mapping(target = "firstName", source = "firstName")
    @Mapping(target = "lastName", source = "lastName")
    @Mapping(target = "preferredLocale", source = "langKey")
    @Mapping(target = "version", source = "version")
    UserPublicDTO toPublic(User user);
}
