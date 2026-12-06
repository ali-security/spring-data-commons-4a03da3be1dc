/*
 * Copyright 2015-2024 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.springframework.data.web;

import static java.util.Collections.*;
import static org.assertj.core.api.Assertions.*;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.beans.NotWritablePropertyException;
import org.springframework.beans.PropertyValues;
import org.springframework.data.util.Lazy;
import org.springframework.data.util.TypeInformation;
import org.springframework.expression.spel.SpelEvaluationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit tests for {@link MapDataBinder}.
 *
 * @author Oliver Gierke
 */
class MapDataBinderUnitTests {

	@Test // DATACMNS-630
	void honorsFormattingAnnotationOnAccessor() {

		var reference = new Date();

		var values = new MutablePropertyValues();
		values.add("foo.date", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX").format(reference));

		Map<String, Object> nested = new HashMap<>();
		nested.put("date", reference);

		assertThat(bind(values)).containsEntry("foo", nested);
	}

	@Test // DATACMNS-630
	void bindsNestedCollectionElement() {

		var values = new MutablePropertyValues();
		values.add("foo.bar.fooBar[0]", "String");

		var result = bind(values);

		List<String> list = new ArrayList<>();
		list.add("String");

		assertThat(result).isEqualTo(singletonMap("foo", singletonMap("bar", singletonMap("fooBar", list))));
	}

	@Test // DATACMNS-630
	void bindsNestedPrimitive() {

		var values = new MutablePropertyValues();
		values.add("foo.firstname", "Dave");
		values.add("foo.lastname", "Matthews");

		var result = bind(values);

		Map<String, Object> dave = new HashMap<>();
		dave.put("firstname", "Dave");
		dave.put("lastname", "Matthews");

		assertThat(result).isEqualTo(singletonMap("foo", dave));
	}

	@Test // DATACMNS-630
	void skipsPropertyNotExposedByTheTypeHierarchy() {

		var values = new MutablePropertyValues();
		values.add("somethingWeird", "Value");

		assertThat(bind(values)).isEqualTo(Collections.emptyMap());
	}

	@Test // DATACMNS-1264
	void dropsMapExpressionsForCollectionReferences() {

		var accessor = new MapDataBinder(Bar.class, new DefaultFormattingConversionService())
				.getPropertyAccessor();

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar['foo']", null)) //
				.withCauseInstanceOf(SpelEvaluationException.class);
	}

	@Test // DATACMNS-1264
	void rejectsExpressionContainingTypeExpression() {

		var accessor = new MapDataBinder(Bar.class, new DefaultFormattingConversionService())
				.getPropertyAccessor();

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[T(java.lang.String)]", null)) //
				.withCauseInstanceOf(SpelEvaluationException.class);
	}

	@Test // CVE-2026-41716
	@SuppressWarnings("unchecked")
	void doesNotRetainUnknownPropertyNamesOfTargetType() {

		var values = new MutablePropertyValues();

		for (var i = 0; i < 1000; i++) {
			values.add("unknown" + i, "Value");
		}

		assertThat(bind(values)).isEmpty();

		var properties = (Lazy<Map<String, TypeInformation<?>>>) ReflectionTestUtils
				.getField(TypeInformation.of(Root.class), "fields");

		assertThat(properties.get().keySet()).contains("foo", "bar").noneMatch(it -> it.startsWith("unknown"));
	}

	@Test // GH-3495
	void acceptsValuesWithinConfiguredMaxCollectionSize() {

		MapDataBinder dataBinder = new MapDataBinder(Bar.class, new DefaultFormattingConversionService());
		dataBinder.setAutoGrowCollectionLimit(300);
		var accessor = dataBinder.getPropertyAccessor();

		accessor.setPropertyValue("fooBar[299]", "Spring");

		assertThat((Collection<?>) dataBinder.getTarget().get("fooBar")).hasSize(300);
	}

	@Test // GH-3495
	void rejectsValuesBeyondConfiguredMaxCollectionSize() {

		var accessor = new MapDataBinder(Bar.class, new DefaultFormattingConversionService())
			.getPropertyAccessor();

		assertThatNoException().isThrownBy(() -> accessor.setPropertyValue("fooBar[299]", "Spring"));

		assertThatExceptionOfType(NotWritablePropertyException.class) //
			.isThrownBy(() -> accessor.setPropertyValue("fooBar[2000]", "Spring")) //
			.withCauseInstanceOf(SpelEvaluationException.class);
	}

	@Test // GH-3495
	void rejectsInitialValueBeyondMaxCollectionSize() {

		MapDataBinder dataBinder = new MapDataBinder(Bar.class, new DefaultFormattingConversionService());
		var accessor = dataBinder.getPropertyAccessor();

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[" + MapDataBinder.DEFAULT_COLLECTION_LIMIT + "]", "Spring")) //
				.withCauseInstanceOf(SpelEvaluationException.class);

		assertThat((Collection<?>) dataBinder.getTarget().get("fooBar")).isEmpty();
	}

	@Test // GH-3495
	void honorsCollectionSizeLimitGivenOnConstruction() {

		var conversionService = new DefaultFormattingConversionService();

		MapDataBinder dataBinder = new MapDataBinder(Bar.class, conversionService, 10);
		dataBinder.getPropertyAccessor().setPropertyValue("fooBar[9]", "Spring");

		assertThat(dataBinder.getAutoGrowCollectionLimit()).isEqualTo(10);
		assertThat((Collection<?>) dataBinder.getTarget().get("fooBar")).hasSize(10);

		MapDataBinder exceedingBinder = new MapDataBinder(Bar.class, conversionService, 10);
		var accessor = exceedingBinder.getPropertyAccessor();

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[10]", "Spring")) //
				.withCauseInstanceOf(SpelEvaluationException.class);

		assertThat((Collection<?>) exceedingBinder.getTarget().get("fooBar")).isEmpty();
	}

	@Test // GH-3495
	@SuppressWarnings("unchecked")
	void doesNotAllocateCollectionForExcessiveIndexOnBinding() {

		var values = new MutablePropertyValues();
		values.add("bar.fooBar[" + (Integer.MAX_VALUE - 1) + "]", "Spring");

		var result = bind(values);

		assertThat((Map<String, Object>) result.get("bar")).hasEntrySatisfying("fooBar",
				it -> assertThat((Collection<?>) it).isEmpty());
	}

	@Test // GH-3495
	void rejectsAssignmentWithinExpression() {

		MapDataBinder dataBinder = new MapDataBinder(Bar.class, new DefaultFormattingConversionService());
		var accessor = dataBinder.getPropertyAccessor();

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[unknown=1]", "Spring")) //
				.withCauseInstanceOf(SpelEvaluationException.class);

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[unknown++]", "Spring")) //
				.withCauseInstanceOf(SpelEvaluationException.class);

		assertThatExceptionOfType(NotWritablePropertyException.class) //
				.isThrownBy(() -> accessor.setPropertyValue("fooBar[--unknown]", "Spring")) //
				.withCauseInstanceOf(SpelEvaluationException.class);

		assertThat(dataBinder.getTarget()).doesNotContainKey("unknown");
	}

	private static Map<String, Object> bind(PropertyValues values) {

		var binder = new MapDataBinder(Root.class, new DefaultFormattingConversionService());
		binder.bind(values);

		return binder.getTarget();
	}

	interface Root {

		Foo getFoo();

		Bar getBar();
	}

	interface Foo {

		Bar getBar();

		String getLastname();

		String getFirstname();

		@DateTimeFormat(iso = ISO.DATE_TIME)
		Date getDate();
	}

	interface Bar {
		Collection<String> getFooBar();
	}
}
