package com.olimpiici.arena.domain;

public class UserPoints implements Comparable<UserPoints> {
	public Long userId;
	public String firstName;
	public String lastName;
	public Integer points;
	public String perProblemJson;
	public Integer timeInMillis;

	public UserPoints(Long userId, String firstName, String lastName, Integer points) {
		super();
		this.userId = userId;
		this.firstName = firstName;
		this.lastName = lastName;
		this.points = points;
	}

	public UserPoints(Long userId, String firstName, String lastName, Integer points, Integer timeInMillis) {
		this(userId, firstName, lastName, points);
		this.timeInMillis = timeInMillis;
	}

	public void setUser(String firstName, String lastName) {
		this.firstName = firstName;
		this.lastName = lastName;
	}

	public Integer getPoints() {
		return points;
	}

	public void setPoints(Integer points) {
		this.points = points;
	}

	@Override
	public int compareTo(UserPoints o) {
		return Integer.compare(o.points, this.points);
	}
}
